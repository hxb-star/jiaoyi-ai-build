package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 担保申请、回调验签幂等与投标门集成测试，使用真实 MySQL 和模拟签名通道。
 */
class FinanceBondIntegrationTest extends IntegrationTestBase {

    private static final String CALLBACK_SECRET = "local-demo-finance-secret";
    private static final String CALLBACK_URL = "/api/finance/callbacks/";

    @Test
    void requiresActiveBondOnlyForNewBidWritesAndKeepsIdempotentReplay() throws Exception {
        long lotId = lotWithBond(50000);

        ResultActions noBond = submitEnvelope("supplier_a", lotId, "bond-key-0001", envelopeFor(800000));
        noBond.andExpect(status().isConflict());
        assertThat(json(noBond).path("code").asText()).isEqualTo("BOND_REQUIRED");

        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        assertThat(bond.path("status").asText()).isEqualTo("PENDING");
        assertThat(bond.path("amountCents").asLong()).isEqualTo(50000);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();
        assertThat(bond.path("orders").get(0).path("purpose").asText()).isEqualTo("ACTIVATE");

        submitEnvelope("supplier_a", lotId, "bond-key-0001", envelopeFor(800000))
                .andExpect(status().isConflict());

        JsonNode activated = callback("PAY", "evt-activate-1", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-ACT-1", clock.now().getEpochSecond(), null);
        assertThat(activated.path("applied").asBoolean()).isTrue();
        assertThat(activated.path("duplicate").asBoolean()).isFalse();
        assertThat(activated.path("bondStatus").asText()).isEqualTo("ACTIVE");
        assertThat(auditCount("BID_BOND_ACTIVATED")).isEqualTo(1);

        String idempotencyKey = "bond-key-0001";
        SealedEnvelope envelope = envelopeFor(800000);
        JsonNode first = json(submitEnvelope("supplier_a", lotId, idempotencyKey, envelope)
                .andExpect(status().isOk()));
        int versions = countBidRevisions(lotId);

        // 担保后来被退还，不应破坏此前成功投标的幂等重放。
        jdbc.update("UPDATE finance_bond SET status = 'RELEASED' WHERE lot_id = ? AND supplier_org_id = ?",
                lotId, supplierAOrgId);
        JsonNode replay = json(submitEnvelope("supplier_a", lotId, idempotencyKey, envelope)
                .andExpect(status().isOk()));
        assertThat(replay.path("versionNo").asInt()).isEqualTo(first.path("versionNo").asInt());
        assertThat(countBidRevisions(lotId)).isEqualTo(versions);

        // 超过时间窗后，原文一致的已知事件仍返回首次保存的响应，不重复迁移。
        clock.advance(java.time.Duration.ofSeconds(301));
        ResultActions duplicateAction = callbackRawAt("PAY", "evt-activate-1", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-ACT-1", T0.getEpochSecond(), T0, null);
        duplicateAction.andExpect(status().isOk());
        JsonNode duplicate = json(duplicateAction);
        assertThat(duplicate.path("duplicate").asBoolean()).isTrue();
        // 原文一致的已知事件返回首次保存的业务结果；数据库当前担保状态可能已被后续流程推进。
        assertThat(duplicate.path("bondStatus").asText()).isEqualTo("ACTIVE");
        assertThat(auditCount("BID_BOND_ACTIVATED")).isEqualTo(1);

        // 同一事件 ID 换原文并重新签名，必须拒绝而不是覆盖首次响应。
        ResultActions conflict = callbackRaw("PAY", "evt-activate-1", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-OTHER", clock.now().getEpochSecond());
        conflict.andExpect(status().isConflict());
        assertThat(json(conflict).path("code").asText()).isEqualTo("CALLBACK_EVENT_CONFLICT");
    }

    @Test
    void tamperedOrStaleNewCallbackIsRejectedWithoutMutation() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();

        long timestamp = clock.now().getEpochSecond();
        ResultActions tampered = callbackRaw("PAY", "evt-bad-sig", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-1", timestamp, "00".repeat(32));
        tampered.andExpect(status().isUnauthorized());
        assertThat(bondStatus(lotId)).isEqualTo("PENDING");
        assertThat(callbackCount()).isZero();

        ResultActions stale = callbackRaw("PAY", "evt-stale", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-2", timestamp - 301);
        stale.andExpect(status().isBadRequest());
        assertThat(json(stale).path("code").asText()).isEqualTo("CALLBACK_TIMESTAMP_INVALID");
        assertThat(bondStatus(lotId)).isEqualTo("PENDING");
        assertThat(callbackCount()).isZero();
        assertThat(auditCount("BID_BOND_ACTIVATED")).isZero();
    }

    @Test
    void guaranteeMustCoverDeadlineAndFailedActivationCannotBid() throws Exception {
        long lotId = lotWithBond(50000);

        ResultActions expired = postJson("/api/lots/" + lotId + "/bonds",
                Map.of("bondType", "GUARANTEE", "validUntil", T0.plusSeconds(1800).toString()), "supplier_a");
        expired.andExpect(status().isBadRequest());
        assertThat(json(expired).path("code").asText()).isEqualTo("GUARANTEE_EXPIRED");

        JsonNode guarantee = applyBond(lotId, "supplier_a", "GUARANTEE", T0.plusSeconds(7200));
        assertThat(guarantee.path("channel").asText()).isEqualTo("BANK");
        String orderNo = guarantee.path("orders").get(0).path("orderNo").asText();
        JsonNode activated = callback("BANK", "evt-guarantee-1", orderNo, "ORDER_SUCCEEDED",
                50000, "BANK-1", clock.now().getEpochSecond(), null);
        assertThat(activated.path("bondStatus").asText()).isEqualTo("ACTIVE");
        submitEnvelope("supplier_a", lotId, "guarantee-key-1", envelopeFor(800000))
                .andExpect(status().isOk());

        long failedLotId = lotWithBond(50000);
        JsonNode failedBond = applyBond(failedLotId, "supplier_b", "CASH", null);
        String failedOrder = failedBond.path("orders").get(0).path("orderNo").asText();
        JsonNode failed = callback("PAY", "evt-activate-failed", failedOrder, "ORDER_FAILED",
                50000, null, clock.now().getEpochSecond(), "渠道扣款失败");
        assertThat(failed.path("applied").asBoolean()).isTrue();
        assertThat(failed.path("bondStatus").asText()).isEqualTo("FAILED");
        submitEnvelope("supplier_b", failedLotId, "failed-bond-key-1", envelopeFor(810000))
                .andExpect(status().isConflict());
    }

    @Test
    void successfulActivationCannotBeReversedByLateFailureEvent() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();

        callback("PAY", "evt-ok-1", orderNo, "ORDER_SUCCEEDED",
                50000, "EXT-OK", clock.now().getEpochSecond(), null);
        JsonNode lateFailure = callback("PAY", "evt-late-fail", orderNo, "ORDER_FAILED",
                50000, null, clock.now().getEpochSecond(), "迟到失败");
        assertThat(lateFailure.path("applied").asBoolean()).isFalse();
        assertThat(lateFailure.path("orderStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(lateFailure.path("bondStatus").asText()).isEqualTo("ACTIVE");
        assertThat(lateFailure.path("message").asText()).contains("忽略");

        JsonNode replay = callback("PAY", "evt-late-fail", orderNo, "ORDER_FAILED",
                50000, null, clock.now().getEpochSecond(), "迟到失败");
        assertThat(replay.path("duplicate").asBoolean()).isTrue();
        assertThat(replay.path("applied").asBoolean()).isEqualTo(lateFailure.path("applied").asBoolean());
        assertThat(replay.path("orderStatus").asText()).isEqualTo(lateFailure.path("orderStatus").asText());
        assertThat(replay.path("bondStatus").asText()).isEqualTo(lateFailure.path("bondStatus").asText());
        assertThat(replay.path("message").asText()).isEqualTo(lateFailure.path("message").asText());
        assertThat(auditCount("BID_BOND_ACTIVATED")).isEqualTo(1);

        // 金额与订单不符的已验签事件保存固定拒绝响应，渠道重试不会无限改变状态。
        ResultActions mismatchAction = callbackRaw("PAY", "evt-wrong-amount", orderNo, "ORDER_FAILED",
                49000, null, clock.now().getEpochSecond());
        mismatchAction.andExpect(status().isBadRequest());
        JsonNode mismatch = json(mismatchAction);
        assertThat(mismatch.path("accepted").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT outcome FROM finance_callback WHERE channel='PAY' AND event_id='evt-wrong-amount'",
                String.class)).isEqualTo("REJECTED");
    }

    private long lotWithBond(long bondCents) throws Exception {
        Map<String, Object> draft = draft("担保测试项目", 100000, T0.plusSeconds(3600), 60);
        draft.put("bidBondCents", bondCents);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated());
        long lotId = json(created).path("lot").path("id").asLong();
        mvc.perform(post("/api/lots/" + lotId + "/publish").with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isOk());
        return lotId;
    }

    private JsonNode applyBond(long lotId, String username, String type, Instant validUntil) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bondType", type);
        if (validUntil != null) {
            body.put("validUntil", validUntil.toString());
        }
        ResultActions response = postJson("/api/lots/" + lotId + "/bonds", body, username);
        response.andExpect(status().isCreated());
        return json(response);
    }

    private ResultActions callbackRaw(String channel, String eventId, String orderNo, String eventType,
                                      long amountCents, String externalTradeNo, long timestamp)
            throws Exception {
        return callbackRaw(channel, eventId, orderNo, eventType, amountCents, externalTradeNo,
                timestamp, null);
    }

    private ResultActions callbackRaw(String channel, String eventId, String orderNo, String eventType,
                                      long amountCents, String externalTradeNo, long timestamp,
                                      String signatureOverride) throws Exception {
        return callbackRawAt(channel, eventId, orderNo, eventType, amountCents, externalTradeNo,
                timestamp, clock.now(), signatureOverride);
    }

    private ResultActions callbackRawAt(String channel, String eventId, String orderNo, String eventType,
                                        long amountCents, String externalTradeNo, long timestamp,
                                        Instant occurredAt, String signatureOverride) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("orderNo", orderNo);
        payload.put("amountCents", amountCents);
        payload.put("externalTradeNo", externalTradeNo);
        payload.put("occurredAt", occurredAt.toString());
        if ("ORDER_FAILED".equals(eventType)) {
            payload.put("failureReason", "模拟渠道失败");
        }
        String rawBody = objectMapper.writeValueAsString(payload);
        String signature = FinanceSignature.sign(CALLBACK_SECRET, Long.toString(timestamp), channel,
                eventId, rawBody);
        if (signatureOverride != null) {
            signature = signatureOverride;
        }
        return mvc.perform(post(CALLBACK_URL + channel)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Finance-Event-Id", eventId)
                .header("X-Finance-Timestamp", Long.toString(timestamp))
                .header("X-Finance-Signature", signature)
                .content(rawBody));
    }

    private JsonNode callback(String channel, String eventId, String orderNo, String eventType,
                              long amountCents, String externalTradeNo, long timestamp,
                              String failureReason) throws Exception {
        MvcResult result = callbackRaw(channel, eventId, orderNo, eventType, amountCents,
                externalTradeNo, timestamp).andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode json = objectMapper.readTree(body);
        if (result.getResponse().getStatus() != 200) {
            throw new AssertionError("回调未成功: HTTP " + result.getResponse().getStatus() + " body=" + body);
        }
        return json;
    }

    private int countBidRevisions(long lotId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision WHERE lot_id = ?",
                Integer.class, lotId);
        return count == null ? 0 : count;
    }

    private String bondStatus(long lotId) {
        return jdbc.queryForObject("SELECT status FROM finance_bond WHERE lot_id = ?", String.class, lotId);
    }

    private int callbackCount() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM finance_callback", Integer.class);
        return count == null ? 0 : count;
    }
}
