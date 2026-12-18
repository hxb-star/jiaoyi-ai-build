package com.jiaoyi.opening;

import java.time.Instant;

public record OpeningRecord(
        long id,
        long lotId,
        long bidId,
        int revisionNo,
        long supplierOrgId,
        OpeningOutcome outcome,
        Long priceCents,
        String payloadJson,
        String reason,
        Instant openedAt) {
}
