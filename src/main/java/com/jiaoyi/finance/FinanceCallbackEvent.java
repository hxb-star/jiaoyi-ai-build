package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 已保存的验签回调事件，记录首次处理结果以支持幂等重放和冲突识别。
 *
 * @param id 回调事件记录主键
 * @param channel 回调来源通道编码：PAY 或 BANK
 * @param eventId 外部通道提供的事件唯一标识，与 channel 组合唯一
 * @param bodySha256 回调原始请求体的 SHA-256 摘要，用于判断重放原文是否一致
 * @param eventType 回调事件类型编码，如 ORDER_SUCCEEDED、ORDER_FAILED；报文无效时可为 null
 * @param orderNo 回调关联的担保订单编号；报文无效时可为 null
 * @param outcome 处理结果摘要编码：APPLIED、IGNORED 或 REJECTED
 * @param responseStatus 首次处理时返回给通道的 HTTP 状态码
 * @param responseBody 首次处理时保存的响应体，用于原文一致重放
 * @param processedAt 回调处理完成时间（UTC）
 */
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
