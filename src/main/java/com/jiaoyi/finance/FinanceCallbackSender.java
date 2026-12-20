package com.jiaoyi.finance;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.jiaoyi.common.ApiException;

/**
 * 模拟担保通道向本应用现有回调接口发送已签名请求的 HTTP 发送器。
 * 回调地址必须指向本应用的 {@code POST /api/finance/callbacks/{channel}}，由现有验签入口完成状态迁移。
 */
@Component
public class FinanceCallbackSender {

    private final RestClient client;

    public FinanceCallbackSender(RestClient.Builder builder,
                                 @Value("${app.finance.callback-base-url:http://127.0.0.1:8080}")
                                 String callbackBaseUrl) {
        this.client = builder.baseUrl(callbackBaseUrl).build();
    }

    /**
     * 把已签名的回调报文发送给现有回调接口，并透传其 HTTP 状态码与响应体。
     *
     * @param channel 担保通道：PAY 或 BANK
     * @param eventId 渠道侧为本次回调分配的唯一事件 ID
     * @param timestamp 秒级 Unix 时间戳
     * @param signature 对 timestamp、channel、eventId 与原始报文的 HMAC-SHA256 小写 hex
     * @param rawBody 原始 JSON 报文
     * @return 回调接口返回的状态码与响应体；4xx 响应同样原样返回
     */
    public FinanceCallbackResult send(String channel, String eventId, String timestamp,
                                      String signature, String rawBody) {
        try {
            ResponseEntity<String> response = client.post()
                    .uri("/api/finance/callbacks/{channel}", channel)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Finance-Event-Id", eventId)
                    .header("X-Finance-Timestamp", timestamp)
                    .header("X-Finance-Signature", signature)
                    .body(rawBody)
                    .retrieve()
                    .toEntity(String.class);
            return new FinanceCallbackResult(response.getStatusCode().value(), response.getBody(), false);
        } catch (RestClientResponseException e) {
            // 验签失败、时间窗过期等 4xx/5xx 是回调接口的确定结果，原样交给调用方而不是当作网络故障。
            return new FinanceCallbackResult(e.getStatusCode().value(), e.getResponseBodyAsString(), false);
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SIMULATED_CALLBACK_FAILED",
                    "模拟回调发送失败，请稍后重试");
        }
    }
}
