package com.jiaoyi.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockMvcClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.jiaoyi.common.ApiException;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 模拟回调发送器的错误边界：网络不可达映射为 502，回调 4xx 响应原样透传。
 */
class FinanceCallbackSenderTest extends IntegrationTestBase {

    @Autowired
    RestClient.Builder restClientBuilder;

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

    @Test
    void hangingCallbackTimesOutAsBadGateway() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverPool = Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(serverPool);
        server.createContext("/api/finance/callbacks/PAY", exchange -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        ExecutorService clientPool = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            return thread;
        });
        try {
            FinanceCallbackSender sender = new FinanceCallbackSender(restClientBuilder,
                    "http://127.0.0.1:" + server.getAddress().getPort());
            Future<Throwable> future = clientPool.submit(() ->
                    catchThrowable(() -> sender.send("PAY", "evt-timeout", "1", "sig", "{}")));

            Throwable thrown = future.get(1, TimeUnit.SECONDS);

            assertThat(thrown).isInstanceOf(ApiException.class);
            ApiException error = (ApiException) thrown;
            assertThat(error.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(error.code()).isEqualTo("SIMULATED_CALLBACK_FAILED");
        } finally {
            clientPool.shutdownNow();
            server.stop(0);
            serverPool.shutdownNow();
        }
    }
}
