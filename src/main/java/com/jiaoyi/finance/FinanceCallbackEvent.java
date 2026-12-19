package com.jiaoyi.finance;

import java.time.Instant;

/** 已保存的验签回调事件。 */
public record FinanceCallbackEvent(
        long id,
        String channel,
        String eventId,
        String bodySha256,
        String eventType,
        String orderNo,
        String outcome,
        int responseStatus,
        String responseBody,
        Instant processedAt) {
}
