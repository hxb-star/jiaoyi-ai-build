package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 担保订单领域对象，记录担保激活或结算时向外部通道发起的请求及其结果。
 *
 * @param id 担保订单主键
 * @param orderNo 担保订单业务编号，以 FO- 开头且唯一
 * @param bondId 所属担保记录 ID
 * @param purpose 订单用途：激活、退还、解除或没收
 * @param channel 处理该订单的外部通道
 * @param amountCents 订单金额（分）
 * @param status 当前订单状态
 * @param createdBy 创建该订单的用户 ID；系统补偿结算记录为项目创建人
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 * @param completedAt 订单进入成功或失败终态的时间（UTC）；待处理时为 null
 * @param externalTradeNo 外部通道返回的交易流水号；尚未返回时为 null
 * @param failureReason 订单失败原因；成功或待处理时为 null
 */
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
