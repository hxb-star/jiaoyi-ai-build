package com.jiaoyi.archive;

import java.time.Instant;

public record ArchiveRecord(
        long lotId,
        String snapshotJson,
        String snapshotSha256,
        String auditHeadHash,
        long createdBy,
        Instant createdAt) {
}
