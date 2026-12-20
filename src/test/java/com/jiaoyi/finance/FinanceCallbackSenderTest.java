package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockMvcClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.jiaoyi.common.ApiException;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 模拟回调发送器的错误边界：网络不可达映射为 502，回调 4xx 响应原样透传。
 */
class FinanceCallbackSenderTest extends IntegrationTestBase {

    @Test
    void rejectsWithBadGatewayWhenCallbackIsUnreachable() {
        RestClient.Builder builder = RestClient.builder().requestFactory((uri, method) -> {
            throw new IOException("拒绝连接");
        });
        FinanceCallbackSender sender = new FinanceCallbackSender(builder, "http://127.0.0.1:8080");

        Throwable thrown = catchThrowable(() -> sender.send("PAY", "evt-x", "1", "sig", "{}"));

        assertThat(thrown).isInstanceOf(ApiException.class);
        ApiException error = (ApiException) thrown;
        assertThat(error.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(error.code()).isEqualTo("SIMULATED_CALLBACK_FAILED");
    }

    @Test
    void mismatchedSecretIsRejectedThroughSender() throws Exception {
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(new MockMvcClientHttpRequestFactory(mvc));
        FinanceCallbackSender sender = new FinanceCallbackSender(builder, "http://127.0.0.1:8080");
        String rawBody = "{\"eventType\":\"ORDER_SUCCEEDED\",\"orderNo\":\"FO-X\",\"amountCents\":1}";
        long timestamp = clock.now().getEpochSecond();
        String eventId = "evt-sender-mismatch";
        String signature = FinanceSignature.sign("other-secret", Long.toString(timestamp), "PAY",
                eventId, rawBody);

        FinanceCallbackResult result = sender.send("PAY", eventId, Long.toString(timestamp),
                signature, rawBody);

        assertThat(result.status()).isEqualTo(401);
        assertThat(result.body()).contains("CALLBACK_SIGNATURE_INVALID");
        assertThat(result.duplicate()).isFalse();
    }
}
