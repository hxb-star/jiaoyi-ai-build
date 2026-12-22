package com.jiaoyi.finance;

import java.time.Instant;
import java.util.List;

/**
 * 对账批次领域对象，保存某通道在指定基准时间的对账统计与逐笔结果。
 *
 * @param id 对账批次主键
 * @param channel 被对账的通道编码：PAY 或 BANK
 * @param asOf 对账基准时间（UTC），仅纳入该时间及之前创建的内部订单
 * @param createdBy 提交该批次的监管用户 ID
 * @param createdAt 批次创建时间（UTC）
 * @param totalInternal 内部订单总笔数
 * @param totalExternal 外部对账单总笔数
 * @param matchedCount 对账一致的笔数
 * @param diffCount 存在差异的笔数
 * @param items 逐笔对账结果列表
 */
public record ReconciliationBatch(
        long id,
        String channel,
        Instant asOf,
        long createdBy,
        Instant createdAt,
        int totalInternal,
        int totalExternal,
        int matchedCount,
        int diffCount,
        List<ReconciliationItem> items) {
}
