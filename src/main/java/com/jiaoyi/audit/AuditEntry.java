package com.jiaoyi.audit;

import java.time.Instant;

public record AuditEntry(
        long id,
        long seq,
        Instant occurredAt,
        Long actorId,
        String actorUsername,
        String action,
        String entityType,
        long entityId,
        String detailsJson,
        String prevHash,
        String entryHash) {
}
