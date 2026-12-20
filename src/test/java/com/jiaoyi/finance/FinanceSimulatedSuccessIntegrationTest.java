package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.client.MockMvcClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 模拟渠道成功回调接口的集成测试：新接口必须真正经过现有验签回调入口完成担保激活。
 */
class FinanceSimulatedSuccessIntegrationTest extends IntegrationTestBase {

    /**
     * 用 MockMvc 接收 RestClient 的回发请求，避免测试里真的监听端口。
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class MockMvcRestClientConfig {

        @Bean
        @Primary
        RestClient.Builder mockMvcRestClientBuilder(MockMvc mvc) {
            return RestClient.builder().requestFactory(new MockMvcClientHttpRequestFactory(mvc));
        }
    }

    @Test
    void cashBondSimulationSignsAndActivatesThroughExistingCallback() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        assertThat(bond.path("status").asText()).isEqualTo("PENDING");
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();

        ResultActions response = simulate(orderNo, "supplier_a");
        response.andExpect(status().isOk());
        JsonNode result = json(response);
        assertThat(result.path("applied").asBoolean()).isTrue();
        assertThat(result.path("accepted").asBoolean()).isTrue();
        assertThat(result.path("duplicate").asBoolean()).isFalse();
        assertThat(result.path("outcome").asText()).isEqualTo("APPLIED");
        assertThat(result.path("orderStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(result.path("bondStatus").asText()).isEqualTo("ACTIVE");
        assertThat(result.path("orderNo").asText()).isEqualTo(orderNo);
        assertThat(result.path("eventId").asText()).startsWith("sim-");

        assertThat(jdbc.queryForObject("SELECT status FROM finance_order WHERE order_no = ?",
                String.class, orderNo)).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT external_trade_no FROM finance_order WHERE order_no = ?",
                String.class, orderNo)).startsWith("SIM-");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_bond WHERE lot_id = ?",
                String.class, lotId)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_callback "
                        + "WHERE channel = 'PAY' AND outcome = 'APPLIED' AND event_type = 'ORDER_SUCCEEDED'",
                Integer.class)).isEqualTo(1);
        assertThat(auditCount("BID_BOND_ACTIVATED")).isEqualTo(1);

        submitEnvelope("supplier_a", lotId, "sim-success-bid-1", envelopeFor(800000))
                .andExpect(status().isOk());
    }

    @Test
    void bankGuaranteeSimulationUsesBankChannel() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode guarantee = applyBond(lotId, "supplier_a", "GUARANTEE", T0.plusSeconds(7200));
        String orderNo = guarantee.path("orders").get(0).path("orderNo").asText();

        JsonNode result = json(simulate(orderNo, "supplier_a").andExpect(status().isOk()));
        assertThat(result.path("applied").asBoolean()).isTrue();
        assertThat(result.path("bondStatus").asText()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT channel FROM finance_callback WHERE outcome = 'APPLIED'",
                String.class)).isEqualTo("BANK");
    }

    @Test
    void onlyOwningSupplierCanSimulateSuccess() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();

        ResultActions otherSupplier = simulate(orderNo, "supplier_b");
        otherSupplier.andExpect(status().isForbidden());
        assertThat(json(otherSupplier).path("code").asText()).isEqualTo("ORDER_FORBIDDEN");

        simulate(orderNo, "buyer").andExpect(status().isForbidden());

        ResultActions missing = simulate("FO-NOT-EXIST", "supplier_a");
        missing.andExpect(status().isNotFound());
        assertThat(json(missing).path("code").asText()).isEqualTo("ORDER_NOT_FOUND");

        assertThat(bondStatus(lotId)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_callback", Integer.class)).isZero();
        assertThat(auditCount("BID_BOND_ACTIVATED")).isZero();
    }

    @Test
    void nonActivationOrderIsRejected() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        long bondId = bond.path("id").asLong();
        String activateOrderNo = bond.path("orders").get(0).path("orderNo").asText();
        jdbc.update("INSERT INTO finance_order "
                        + "(order_no, bond_id, purpose, channel, amount_cents, status, created_by, created_at, updated_at) "
                        + "VALUES (?, ?, 'REFUND', 'PAY', ?, 'SUCCEEDED', ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                "FO-REFUND-SIM-TEST", bondId, bond.path("amountCents").asLong(), supplierAId);

        ResultActions rejected = simulate("FO-REFUND-SIM-TEST", "supplier_a");
        rejected.andExpect(status().isConflict());
        assertThat(json(rejected).path("code").asText()).isEqualTo("ORDER_NOT_ACTIVATABLE");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_order WHERE order_no = ?",
                String.class, activateOrderNo)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_callback", Integer.class)).isZero();
    }

    @Test
    void terminalOrderReplayIsIgnoredWithoutExtraAudit() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();
        simulate(orderNo, "supplier_a").andExpect(status().isOk());
        String tradeNoBefore = jdbc.queryForObject(
                "SELECT external_trade_no FROM finance_order WHERE order_no = ?", String.class, orderNo);

        ResultActions replay = simulate(orderNo, "supplier_a");
        replay.andExpect(status().isOk());
        JsonNode result = json(replay);
        assertThat(result.path("applied").asBoolean()).isFalse();
        assertThat(result.path("outcome").asText()).isEqualTo("IGNORED");
        assertThat(result.path("orderStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(result.path("bondStatus").asText()).isEqualTo("ACTIVE");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_callback", Integer.class)).isEqualTo(2);
        assertThat(auditCount("BID_BOND_ACTIVATED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT external_trade_no FROM finance_order WHERE order_no = ?",
                String.class, orderNo)).isEqualTo(tradeNoBefore);
    }

    @Test
    void unauthenticatedSimulationIsRejected() throws Exception {
        long lotId = lotWithBond(50000);
        JsonNode bond = applyBond(lotId, "supplier_a", "CASH", null);
        String orderNo = bond.path("orders").get(0).path("orderNo").asText();

        mvc.perform(post("/api/finance/orders/" + orderNo + "/simulate-success"))
                .andExpect(status().isUnauthorized());
        assertThat(bondStatus(lotId)).isEqualTo("PENDING");
    }

    private long lotWithBond(long bondCents) throws Exception {
        Map<String, Object> draft = draft("模拟担保成功回调测试项目", 100000, T0.plusSeconds(3600), 60);
        draft.put("bidBondCents", bondCents);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(draft)))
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

    private ResultActions simulate(String orderNo, String username) throws Exception {
        return postAs("/api/finance/orders/" + orderNo + "/simulate-success", username);
    }

    private String bondStatus(long lotId) {
        return jdbc.queryForObject("SELECT status FROM finance_bond WHERE lot_id = ?", String.class, lotId);
    }
}
