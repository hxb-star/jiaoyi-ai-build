package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 外部担保通道回调正文；签名覆盖原始 JSON 字节，而不是反序列化后的对象。
 *
 * @param eventType 回调事件类型：ORDER_SUCCEEDED 或 ORDER_FAILED
 * @param orderNo 回调关联的担保订单编号
 * @param amountCents 通道回传的订单金额（分），用于与内部订单核对
 * @param externalTradeNo 外部通道生成的交易流水号
 * @param occurredAt 通道侧事件发生时间（UTC）
 * @param failureReason 通道返回的失败原因；成功回调时为 null
 */
public record FinanceCallbackPayload(
        String eventType,
        String orderNo,
        Long amountCents,
        String externalTradeNo,
        Instant occurredAt,
        String failureReason) {
}
