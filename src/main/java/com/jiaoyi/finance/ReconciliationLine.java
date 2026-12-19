package com.jiaoyi.finance;

import java.time.Instant;

/** 外部通道对账单的一行；orderNo 为唯一匹配键。 */
public record ReconciliationLine(
        String orderNo,
        Long amountCents,
        String status,
        String externalTradeNo,
        Instant occurredAt) {
}
