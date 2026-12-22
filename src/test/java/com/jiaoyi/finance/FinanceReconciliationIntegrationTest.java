package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.support.IntegrationTestBase;

/** 对账五类差异、金额优先与重复对账单行拒绝的集成测试。 */
class FinanceReconciliationIntegrationTest extends IntegrationTestBase {

    private static final String SECRET = "local-demo-finance-secret";

    @Test
    void classifiesFiveOutcomesAndRejectsDuplicateStatementLines() throws Exception {
        PreparedOrders orders = prepareFourInternalOrders();
        Map<String, Object> request = request("PAY", orders.asOf, List.of(
                line(orders.matchedNo, 50000, "SUCCEEDED", "EXT-MATCHED"),
                line(orders.amountMismatchNo, 49000, "SUCCEEDED", "EXT-AMOUNT"),
                line(orders.statusMismatchNo, 50000, "SUCCEEDED", "EXT-STATUS"),
                line("FO-EXTERNAL-ONLY", 100, "SUCCEEDED", "EXT-ONLY")));

        ResultActions denied = postJson("/api/finance/reconciliations", request, "buyer");
        denied.andExpect(status().isForbidden());
        mvc.perform(post("/api/finance/reconciliations").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))).andExpect(status().isUnauthorized());

        ResultActions created = postJson("/api/finance/reconciliations", request, "supervisor");
        created.andExpect(status().isCreated());
        JsonNode batch = json(created);
        assertThat(batch.path("totalInternal").asInt()).isEqualTo(4);
        assertThat(batch.path("totalExternal").asInt()).isEqualTo(4);
        assertThat(batch.path("matchedCount").asInt()).isEqualTo(1);
        assertThat(batch.path("diffCount").asInt()).isEqualTo(4);
        assertThat(classification(batch, orders.matchedNo)).isEqualTo("MATCHED");
        assertThat(classification(batch, orders.amountMismatchNo)).isEqualTo("AMOUNT_MISMATCH");
        assertThat(classification(batch, orders.statusMismatchNo)).isEqualTo("STATUS_MISMATCH");
        assertThat(classification(batch, orders.internalOnlyNo)).isEqualTo("INTERNAL_ONLY");
        assertThat(classification(batch, "FO-EXTERNAL-ONLY")).isEqualTo("EXTERNAL_ONLY");
        assertThat(batch.path("items")).hasSize(5);

        long batchId = batch.path("id").asLong();
        JsonNode fetched = json(getAs("/api/finance/reconciliations/" + batchId, "supervisor")
                .andExpect(status().isOk()));
        assertThat(fetched.path("items")).hasSize(5);
        getAs("/api/finance/reconciliations/" + batchId, "buyer").andExpect(status().isForbidden());

        Map<String, Object> duplicate = request("PAY", orders.asOf, List.of(
                line(orders.matchedNo, 50000, "SUCCEEDED", "EXT-1"),
                line(orders.matchedNo, 50000, "SUCCEEDED", "EXT-2")));
        ResultActions bad = postJson("/api/finance/reconciliations", duplicate, "supervisor");
        bad.andExpect(status().isBadRequest());
        assertThat(json(bad).path("code").asText()).isEqualTo("DUPLICATE_STATEMENT_ORDER");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_batch", Integer.class)).isEqualTo(1);
    }

    @Test
    void amountMismatchTakesPriorityOverStatusMismatchAndFutureOrdersAreExcluded() throws Exception {
        PreparedOrders orders = prepareFourInternalOrders();
        Map<String, Object> request = request("PAY", orders.asOf, List.of(
                line(orders.statusMismatchNo, 49000, "PENDING", "EXT-BOTH")));
        JsonNode batch = json(postJson("/api/finance/reconciliations", request, "supervisor")
                .andExpect(status().isCreated()));
        assertThat(classification(batch, orders.statusMismatchNo)).isEqualTo("AMOUNT_MISMATCH");
        assertThat(batch.path("totalInternal").asInt()).isEqualTo(4);

        Instant beforeOrdersCreated = T0.minusSeconds(1);
        Map<String, Object> earlyRequest = request("PAY", beforeOrdersCreated, List.of());
        JsonNode early = json(postJson("/api/finance/reconciliations", earlyRequest, "supervisor")
                .andExpect(status().isCreated()));
        assertThat(early.path("totalInternal").asInt()).isZero();
        assertThat(early.path("totalExternal").asInt()).isZero();
        assertThat(early.path("items")).isEmpty();
    }

    private PreparedOrders prepareFourInternalOrders() throws Exception {
        long lot1 = lotWithBond(50000);
        JsonNode bond1 = applyBond(lot1, "supplier_a");
        String matchedNo = bond1.path("orders").get(0).path("orderNo").asText();
        callback("PAY", "recon-act-1", matchedNo, "ORDER_SUCCEEDED", 50000, "EXT-ACT-1");

        long lot2 = lotWithBond(50000);
        JsonNode bond2 = applyBond(lot2, "supplier_a");
        String amountMismatchNo = bond2.path("orders").get(0).path("orderNo").asText();

        long lot3 = lotWithBond(50000);
        JsonNode bond3 = applyBond(lot3, "supplier_a");
        String statusMismatchNo = bond3.path("orders").get(0).path("orderNo").asText();
        callback("PAY", "recon-fail-3", statusMismatchNo, "ORDER_FAILED", 50000, null);

        long lot4 = lotWithBond(50000);
        JsonNode bond4 = applyBond(lot4, "supplier_a");
        String internalOnlyNo = bond4.path("orders").get(0).path("orderNo").asText();

        return new PreparedOrders(matchedNo, amountMismatchNo, statusMismatchNo, internalOnlyNo,
                clock.now().plusSeconds(600));
    }

    private long lotWithBond(long bondCents) throws Exception {
        Map<String, Object> draft = draft("对账测试项目", 100000, T0.plusSeconds(3600), 60);
        draft.put("bidBondCents", bondCents);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated());
        long lotId = json(created).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        return lotId;
    }

    private JsonNode applyBond(long lotId, String username) throws Exception {
        ResultActions result = postJson("/api/lots/" + lotId + "/bonds",
                Map.of("bondType", "CASH"), username);
        result.andExpect(status().isCreated());
        return json(result);
    }

    private void callback(String channel, String eventId, String orderNo, String eventType,
                          long amountCents, String externalTradeNo) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("orderNo", orderNo);
        payload.put("amountCents", amountCents);
        payload.put("externalTradeNo", externalTradeNo);
        payload.put("occurredAt", clock.now().toString());
        if ("ORDER_FAILED".equals(eventType)) {
            payload.put("failureReason", "对账测试模拟失败");
        }
        String rawBody = objectMapper.writeValueAsString(payload);
        long timestamp = clock.now().getEpochSecond();
        String signature = FinanceSignature.sign(SECRET, Long.toString(timestamp), channel, eventId, rawBody);
        mvc.perform(post("/api/finance/callbacks/" + channel)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Finance-Event-Id", eventId)
                        .header("X-Finance-Timestamp", Long.toString(timestamp))
                        .header("X-Finance-Signature", signature)
                        .content(rawBody))
                .andExpect(status().isOk());
    }

    private Map<String, Object> request(String channel, Instant asOf, List<Map<String, Object>> lines) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("channel", channel);
        request.put("asOf", asOf.toString());
        request.put("lines", lines);
        return request;
    }

    private Map<String, Object> line(String orderNo, long amountCents, String status, String externalTradeNo) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("orderNo", orderNo);
        line.put("amountCents", amountCents);
        line.put("status", status);
        line.put("externalTradeNo", externalTradeNo);
        line.put("occurredAt", clock.now().toString());
        return line;
    }

    private static String classification(JsonNode batch, String orderNo) {
        for (JsonNode item : batch.path("items")) {
            if (orderNo.equals(item.path("orderNo").asText())) {
                return item.path("classification").asText();
            }
        }
        throw new AssertionError("对账结果缺少订单 " + orderNo);
    }

    /**
     * 对账分类集成测试预置的四笔内部订单及对账基准时间。
     *
     * @param matchedNo 金额与状态均匹配的订单编号
     * @param amountMismatchNo 金额不匹配的订单编号
     * @param statusMismatchNo 可用于验证状态差异的订单编号
     * @param internalOnlyNo 仅内部存在、对账单未包含的订单编号
     * @param asOf 晚于四笔订单创建时间的对账基准时间
     */
    private record PreparedOrders(String matchedNo, String amountMismatchNo, String statusMismatchNo,
                                  String internalOnlyNo, Instant asOf) {
    }
}
