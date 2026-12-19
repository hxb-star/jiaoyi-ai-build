package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 回调签名算法的独立测试：固定输入得到稳定 HMAC 值，任何字段变化都必须导致验签失败。
 */
class FinanceSignatureTest {

    private static final String SECRET = "test-secret";
    private static final String TIMESTAMP = "1768032000";
    private static final String CHANNEL = "PAY";
    private static final String EVENT_ID = "evt-001";
    private static final String BODY = "{\"eventType\":\"ORDER_SUCCEEDED\",\"orderNo\":\"FO-1\","
            + "\"amountCents\":50000,\"externalTradeNo\":\"EXT-1\"}";

    @Test
    void signingIsStableAndVerificationRejectsAnyTampering() {
        String signature = FinanceSignature.sign(SECRET, TIMESTAMP, CHANNEL, EVENT_ID, BODY);

        assertThat(signature).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(FinanceSignature.sign(SECRET, TIMESTAMP, CHANNEL, EVENT_ID, BODY)).isEqualTo(signature);
        assertThat(FinanceSignature.verify(SECRET, TIMESTAMP, CHANNEL, EVENT_ID, BODY, signature)).isTrue();
        assertThat(FinanceSignature.verify(SECRET, TIMESTAMP, CHANNEL, EVENT_ID, BODY + " ", signature)).isFalse();
        assertThat(FinanceSignature.verify(SECRET, TIMESTAMP, CHANNEL, EVENT_ID + "x", BODY, signature)).isFalse();
        assertThat(FinanceSignature.verify(SECRET, "1768032001", CHANNEL, EVENT_ID, BODY, signature)).isFalse();
        assertThat(FinanceSignature.verify("other-secret", TIMESTAMP, CHANNEL, EVENT_ID, BODY, signature)).isFalse();
        assertThat(FinanceSignature.verify(SECRET, TIMESTAMP, CHANNEL, EVENT_ID, BODY, "not-hex")).isFalse();
    }
}
