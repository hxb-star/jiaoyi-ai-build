package com.jiaoyi.audit;

public record AuditVerification(
        boolean valid,
        long totalEntries,
        Long brokenAtSeq,
        String headHash) {
}
