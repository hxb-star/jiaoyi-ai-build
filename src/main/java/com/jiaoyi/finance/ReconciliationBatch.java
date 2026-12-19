package com.jiaoyi.finance;

import java.time.Instant;
import java.util.List;

/** 对账批次领域对象。 */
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
