package com.jiaoyi.finance;

import java.time.Instant;

/** 对账批次持久化行，itemsJson 由服务层解析为 ReconciliationItem 列表。 */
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
