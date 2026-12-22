package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 外部通道对账单的一行；orderNo 为唯一匹配键。
 *
 * @param orderNo 订单编号，同一对账单内唯一
 * @param amountCents 外部通道记录的订单金额（分），须为非负整数
 * @param status 外部订单状态编码：PENDING、SUCCEEDED 或 FAILED
 * @param externalTradeNo 外部通道交易流水号，可为 null
 * @param occurredAt 外部通道记录的业务发生时间（UTC）
 */
public record ReconciliationLine(
        String orderNo,
        Long amountCents,
        String status,
        String externalTradeNo,
        Instant occurredAt) {
}
