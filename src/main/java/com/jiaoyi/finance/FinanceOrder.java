package com.jiaoyi.finance;

import java.time.Instant;

/** 担保订单领域对象。 */
public record FinanceOrder(
        long id,
        String orderNo,
        long bondId,
        FinanceOrderPurpose purpose,
        FinanceChannel channel,
        long amountCents,
        FinanceOrderStatus status,
        long createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        String externalTradeNo,
        String failureReason) {
}
