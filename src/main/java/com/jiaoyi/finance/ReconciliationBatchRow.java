package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 对账批次持久化行，itemsJson 由服务层解析为 ReconciliationItem 列表。
 *
 * @param id 对账批次主键
 * @param channel 被对账的通道编码：PAY 或 BANK
 * @param asOf 对账基准时间（UTC）
 * @param createdBy 提交该批次的监管用户 ID
 * @param createdAt 批次创建时间（UTC）
 * @param totalInternal 内部订单总笔数
 * @param totalExternal 外部对账单总笔数
 * @param matchedCount 对账一致的笔数
 * @param diffCount 存在差异的笔数
 * @param itemsJson 逐笔对账结果列表序列化后的 JSON
 */
public record ReconciliationBatchRow(
        long id,
        String channel,
        Instant asOf,
        long createdBy,
        Instant createdAt,
        int totalInternal,
        int totalExternal,
        int matchedCount,
        int diffCount,
        String itemsJson) {
}
