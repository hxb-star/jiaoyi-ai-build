package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.support.IntegrationTestBase;
import com.jiaoyi.web.FinanceController;
import com.jiaoyi.web.LotController;

/**
 * 结算、补偿与归档后的担保回调闭环，全部跑在真实 MySQL 上。
 */
class FinanceSettlementIntegrationTest extends IntegrationTestBase {

    private static final String SECRET = "local-demo-finance-secret";

    @Autowired LifecycleWorker worker;
    @Autowired FinanceSettlementService settlementService;

    @Test
    void awardReleasesLosersAndArchiveReleasesWinnerOnlyAfterForfeitWindow() throws Exception {
        long lotId = createAwardedLotWithTwoBonds();

        JsonNode bonds = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        JsonNode loserBond = findBond(bonds, supplierBOrgId);
        JsonNode winnerBond = findBond(bonds, supplierAOrgId);
        assertThat(loserBond.path("status").asText()).isEqualTo("ACTIVE");
        JsonNode loserRefund = findOrder(loserBond, "REFUND");
        assertThat(loserRefund.path("status").asText()).isEqualTo("PENDING");
        assertThat(findOrders(loserBond, "REFUND")).hasSize(1);
        assertThat(findOrders(winnerBond, "REFUND")).isEmpty();

        callback("PAY", "evt-refund-loser-" + lotId, loserRefund.path("orderNo").asText(),
                "ORDER_SUCCEEDED", 50000, "EXT-REFUND-1", clock.now().getEpochSecond());
        JsonNode afterRefund = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        assertThat(findBond(afterRefund, supplierBOrgId).path("status").asText()).isEqualTo("RELEASED");

        long winnerBondId = winnerBond.path("id").asLong();
        ResultActions forfeit = postAs("/api/lots/" + lotId + "/bonds/" + winnerBondId + "/forfeit", "buyer");
        forfeit.andExpect(status().isOk());
        JsonNode forfeitView = json(forfeit);
        JsonNode forfeitOrder = findOrder(forfeitView, "FORFEIT");
        assertThat(forfeitOrder.path("status").asText()).isEqualTo("PENDING");
        callback("PAY", "evt-forfeit-" + lotId, forfeitOrder.path("orderNo").asText(),
                "ORDER_SUCCEEDED", 50000, "EXT-FORFEIT-1", clock.now().getEpochSecond());

        JsonNode afterForfeit = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        assertThat(findBond(afterForfeit, supplierAOrgId).path("status").asText()).isEqualTo("FORFEITED");
        postAs("/api/lots/" + lotId + "/archive", "buyer").andExpect(status().isOk());

        JsonNode archivedBonds = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        JsonNode archivedWinner = findBond(archivedBonds, supplierAOrgId);
        assertThat(findOrders(archivedWinner, "REFUND")).isEmpty();
        assertThat(findOrders(archivedWinner, "RELEASE")).isEmpty();
        assertThat(findOrders(archivedWinner, "FORFEIT")).hasSize(1);
    }

    @Test
    void archiveWithoutForfeitReleasesWinnerAndCompensationRetriesFailedSettlement() throws Exception {
        long lotId = createAwardedLotWithTwoBonds();
        postAs("/api/lots/" + lotId + "/archive", "buyer").andExpect(status().isOk());

        JsonNode bonds = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        JsonNode winner = findBond(bonds, supplierAOrgId);
        JsonNode pendingRefund = findOrder(winner, "REFUND");
        assertThat(pendingRefund.path("status").asText()).isEqualTo("PENDING");
        long winnerBondId = winner.path("id").asLong();

        callback("PAY", "evt-refund-fail-" + lotId, pendingRefund.path("orderNo").asText(),
                "ORDER_FAILED", 50000, null, clock.now().getEpochSecond());
        assertThat(jdbc.queryForObject("SELECT status FROM finance_bond WHERE id = ?", String.class, winnerBondId))
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_order WHERE order_no = ?", String.class,
                pendingRefund.path("orderNo").asText())).isEqualTo("FAILED");

        int firstCompensation = settlementService.settleTerminalLots();
        assertThat(firstCompensation).isEqualTo(1);
        assertThat(pendingOrderCount(winnerBondId)).isEqualTo(1);
        int orderCount = orderCount(winnerBondId);

        // 并发触发补偿只允许一笔 PENDING 订单。
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> job = () -> settlementService.settleTerminalLots();
            List<Future<Integer>> futures = pool.invokeAll(List.of(job, job));
            for (Future<Integer> future : futures) {
                assertThat(future.get()).isGreaterThanOrEqualTo(0);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(pendingOrderCount(winnerBondId)).isEqualTo(1);
        assertThat(orderCount(winnerBondId)).isEqualTo(orderCount);
    }

    @Test
    void archiveAfterActivationCallbackStillSettlesThroughCompensation() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH");
        String activationOrderNo = findOrder(bond, "ACTIVATE").path("orderNo").asText();

        clock.advance(Duration.ofSeconds(3601));
        worker.runDueWork();
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("FAILED");
        postAs("/api/lots/" + lotId + "/archive", "buyer").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM finance_bond WHERE lot_id = ?", String.class, lotId))
                .isEqualTo("PENDING");

        // 归档后通道才确认收款：允许担保与订单更新，补偿 worker 再生成应退订单。
        callback("PAY", "evt-late-activate-" + lotId, activationOrderNo,
                "ORDER_SUCCEEDED", 50000, "EXT-LATE-1", clock.now().getEpochSecond());
        assertThat(jdbc.queryForObject("SELECT status FROM finance_bond WHERE lot_id = ?", String.class, lotId))
                .isEqualTo("ACTIVE");

        assertThat(settlementService.settleTerminalLots()).isEqualTo(1);
        JsonNode bonds = json(getAs("/api/lots/" + lotId + "/bonds", "buyer").andExpect(status().isOk()));
        JsonNode archivedBond = findBond(bonds, supplierAOrgId);
        assertThat(findOrder(archivedBond, "REFUND").path("status").asText()).isEqualTo("PENDING");
    }

    private long createAwardedLotWithTwoBonds() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bondA = applyBond(lotId, "supplier_a", "CASH");
        JsonNode bondB = applyBond(lotId, "supplier_b", "CASH");
        callback("PAY", "evt-act-a-" + lotId, findOrder(bondA, "ACTIVATE").path("orderNo").asText(),
                "ORDER_SUCCEEDED", 50000, "EXT-A", clock.now().getEpochSecond());
        callback("PAY", "evt-act-b-" + lotId, findOrder(bondB, "ACTIVATE").path("orderNo").asText(),
                "ORDER_SUCCEEDED", 50000, "EXT-B", clock.now().getEpochSecond());
        submitEnvelope("supplier_a", lotId, "settle-a-" + lotId, envelopeFor(800000))
                .andExpect(status().isOk());
        submitEnvelope("supplier_b", lotId, "settle-b-" + lotId, envelopeFor(850000))
                .andExpect(status().isOk());

        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("PUBLICITY");
        clock.set(T0.plusSeconds(3662));
        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isOk());
        return lotId;
    }

    private long lotWithBond(long bondCents) throws Exception {
        Map<String, Object> draft = draft("结算测试项目", 1000000, T0.plusSeconds(3600), 60);
        draft.put("bidBondCents", bondCents);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated());
        long lotId = json(created).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        return lotId;
    }

    private JsonNode applyBond(long lotId, String username, String type) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bondType", type);
        ResultActions result = postJson("/api/lots/" + lotId + "/bonds", body, username);
        result.andExpect(status().isCreated());
        return json(result);
    }

    private JsonNode callback(String channel, String eventId, String orderNo, String eventType,
                              long amountCents, String externalTradeNo, long timestamp) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("orderNo", orderNo);
        payload.put("amountCents", amountCents);
        payload.put("externalTradeNo", externalTradeNo);
        payload.put("occurredAt", clock.now().toString());
        if ("ORDER_FAILED".equals(eventType)) {
            payload.put("failureReason", "模拟结算失败");
        }
        String rawBody = objectMapper.writeValueAsString(payload);
        String signature = FinanceSignature.sign(SECRET, Long.toString(timestamp), channel, eventId, rawBody);
        ResultActions result = mvc.perform(post("/api/finance/callbacks/" + channel)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Finance-Event-Id", eventId)
                .header("X-Finance-Timestamp", Long.toString(timestamp))
                .header("X-Finance-Signature", signature)
                .content(rawBody));
        result.andExpect(status().isOk());
        return json(result);
    }

    private static JsonNode findBond(JsonNode bonds, long supplierOrgId) {
        for (JsonNode bond : bonds) {
            if (bond.path("supplierOrgId").asLong() == supplierOrgId) {
                return bond;
            }
        }
        throw new AssertionError("未找到供应商担保: " + supplierOrgId);
    }

    private static JsonNode findOrder(JsonNode bond, String purpose) {
        for (JsonNode order : bond.path("orders")) {
            if (purpose.equals(order.path("purpose").asText())) {
                return order;
            }
        }
        throw new AssertionError("未找到用途为 " + purpose + " 的订单");
    }

    private static List<JsonNode> findOrders(JsonNode bond, String purpose) {
        java.util.ArrayList<JsonNode> result = new java.util.ArrayList<>();
        for (JsonNode order : bond.path("orders")) {
            if (purpose.equals(order.path("purpose").asText())) {
                result.add(order);
            }
        }
        return result;
    }

    private int pendingOrderCount(long bondId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM finance_order WHERE bond_id = ? AND status = 'PENDING'", Integer.class, bondId);
        return count == null ? 0 : count;
    }

    private int orderCount(long bondId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM finance_order WHERE bond_id = ?",
                Integer.class, bondId);
        return count == null ? 0 : count;
    }
}
