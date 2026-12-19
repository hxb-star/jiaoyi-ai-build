package com.jiaoyi.objection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.finance.FinanceSignature;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.support.IntegrationTestBase;

/** 公示期异议/投诉必须真实阻断定标，成立后只能终止采购。 */
class ObjectionAwardGateIntegrationTest extends IntegrationTestBase {

    private static final String SECRET = "local-demo-finance-secret";

    @Autowired LifecycleWorker worker;

    @Test
    void openCaseBlocksAwardAndRejectedDecisionUnblocks() throws Exception {
        long lotId = createPublicityLot(false);
        JsonNode filed = fileCase(lotId, "supplier_a", "OBJECTION", "评分排序异议", "请核实最低价排序结果");
        assertThat(filed.path("status").asText()).isEqualTo("OPEN");
        assertThat(filed.path("caseType").asText()).isEqualTo("OBJECTION");
        long caseId = filed.path("id").asLong();

        clock.set(T0.plusSeconds(3662));
        JsonNode blocked = detail("buyer", lotId);
        assertThat(blocked.path("lot").path("awardable").asBoolean()).isFalse();
        assertThat(blocked.path("lot").path("blockingCaseCount").asInt()).isEqualTo(1);

        ResultActions blockedAward = postAs("/api/lots/" + lotId + "/award", "buyer");
        blockedAward.andExpect(status().isConflict());
        assertThat(json(blockedAward).path("code").asText()).isEqualTo("AWARD_BLOCKED_BY_OBJECTION");

        postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "REJECTED", "note", "经复核排序无误"), "supplier_a")
                .andExpect(status().isForbidden());

        JsonNode decided = json(postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "REJECTED", "note", "经复核排序无误"), "buyer")
                .andExpect(status().isOk()));
        assertThat(decided.path("status").asText()).isEqualTo("REJECTED");
        assertThat(detail("buyer", lotId).path("lot").path("awardable").asBoolean()).isTrue();
        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isOk());
    }

    @Test
    void upheldComplaintBlocksAwardAndTerminationRefundsBonds() throws Exception {
        long lotId = createPublicityLot(true);
        JsonNode filed = fileCase(lotId, "supplier_a", "COMPLAINT", "评审程序投诉", "认为评审程序存在瑕疵");
        long caseId = filed.path("id").asLong();

        postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "REJECTED", "note", "采购人无权处理投诉"), "buyer")
                .andExpect(status().isForbidden());
        JsonNode decided = json(postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "UPHELD", "note", "投诉成立，需终止采购"), "supervisor")
                .andExpect(status().isOk()));
        assertThat(decided.path("status").asText()).isEqualTo("UPHELD");

        clock.set(T0.plusSeconds(3662));
        ResultActions blockedAward = postAs("/api/lots/" + lotId + "/award", "buyer");
        blockedAward.andExpect(status().isConflict());
        assertThat(json(blockedAward).path("code").asText()).isEqualTo("AWARD_BLOCKED_BY_OBJECTION");

        JsonNode terminated = json(postJson("/api/lots/" + lotId + "/terminate",
                Map.of("reason", "投诉成立，终止采购并重新组织"), "buyer")
                .andExpect(status().isOk()));
        assertThat(terminated.path("lot").path("status").asText()).isEqualTo("FAILED");
        assertThat(terminated.path("lot").path("failureReason").asText()).contains("投诉成立");
        assertThat(auditCount("LOT_TERMINATED")).isEqualTo(1);

        JsonNode bonds = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        assertThat(bonds).hasSize(1);
        JsonNode bond = bonds.get(0);
        assertThat(bond.path("status").asText()).isEqualTo("ACTIVE");
        boolean refundPending = false;
        for (JsonNode order : bond.path("orders")) {
            if ("REFUND".equals(order.path("purpose").asText())
                    && "PENDING".equals(order.path("status").asText())) {
                refundPending = true;
            }
        }
        assertThat(refundPending).isTrue();
        postAs("/api/lots/" + lotId + "/archive", "buyer").andExpect(status().isOk());
    }

    @Test
    void onlyBidderDuringPublicityCanFileAndOnlyOneDecisionAllowed() throws Exception {
        long lotId = createPublicityLot(false);
        ResultActions notBidder = postJson("/api/lots/" + lotId + "/objections",
                Map.of("caseType", "OBJECTION", "title", "非投标人异议", "content", "未参与本标段投标"),
                "supplier_b");
        notBidder.andExpect(status().isForbidden());
        assertThat(json(notBidder).path("code").asText()).isEqualTo("NOT_A_BIDDER");

        JsonNode filed = fileCase(lotId, "supplier_a", "OBJECTION", "投标人异议", "对公示内容提出异议");
        long caseId = filed.path("id").asLong();

        clock.set(T0.plusSeconds(3662));
        ResultActions closed = postJson("/api/lots/" + lotId + "/objections",
                Map.of("caseType", "OBJECTION", "title", "逾期异议", "content", "公示期已结束再提交"),
                "supplier_a");
        closed.andExpect(status().isConflict());
        assertThat(json(closed).path("code").asText()).isEqualTo("PUBLICITY_CLOSED");

        postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "REJECTED", "note", "异议不成立"), "buyer")
                .andExpect(status().isOk());
        ResultActions second = postJson("/api/objections/" + caseId + "/decision",
                Map.of("decision", "UPHELD", "note", "不能重复决定"), "buyer");
        second.andExpect(status().isConflict());
        assertThat(json(second).path("code").asText()).isEqualTo("CASE_NOT_OPEN");
    }

    private long createPublicityLot(boolean withBond) throws Exception {
        Map<String, Object> draft = draft("异议测试项目", 1000000, T0.plusSeconds(3600), 60);
        if (withBond) {
            draft.put("bidBondCents", 50000);
        }
        long lotId = json(mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated())).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        if (withBond) {
            JsonNode bond = json(postJson("/api/lots/" + lotId + "/bonds",
                    Map.of("bondType", "CASH"), "supplier_a").andExpect(status().isCreated()));
            String orderNo = bond.path("orders").get(0).path("orderNo").asText();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventType", "ORDER_SUCCEEDED");
            payload.put("orderNo", orderNo);
            payload.put("amountCents", 50000);
            payload.put("externalTradeNo", "EXT-OBJ-" + lotId);
            payload.put("occurredAt", T0.toString());
            String rawBody = objectMapper.writeValueAsString(payload);
            long timestamp = T0.getEpochSecond();
            String signature = FinanceSignature.sign(SECRET, Long.toString(timestamp), "PAY",
                    "evt-obj-" + lotId, rawBody);
            mvc.perform(post("/api/finance/callbacks/PAY")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Finance-Event-Id", "evt-obj-" + lotId)
                            .header("X-Finance-Timestamp", Long.toString(timestamp))
                            .header("X-Finance-Signature", signature).content(rawBody))
                    .andExpect(status().isOk());
        }
        submitEnvelope("supplier_a", lotId, "objection-bid-a-" + lotId, envelopeFor(800000))
                .andExpect(status().isOk());
        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("PUBLICITY");
        return lotId;
    }

    private JsonNode fileCase(long lotId, String username, String type, String title, String content)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("caseType", type);
        body.put("title", title);
        body.put("content", content);
        ResultActions result = postJson("/api/lots/" + lotId + "/objections", body, username);
        result.andExpect(status().isCreated());
        return json(result);
    }
}
