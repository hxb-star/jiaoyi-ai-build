package com.jiaoyi.finance;

import java.time.Instant;

/** 外部担保通道回调正文；签名覆盖原始 JSON 字节，而不是反序列化后的对象。 */
public record FinanceCallbackPayload(
        String eventType,
        String orderNo,
        Long amountCents,
        String externalTradeNo,
        Instant occurredAt,
        String failureReason) {
}
