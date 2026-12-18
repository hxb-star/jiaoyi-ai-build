package com.jiaoyi.lot;

import java.time.Instant;

public record TenderLot(
        long id,
        long projectId,
        String lotNo,
        String name,
        long maxPriceCents,
        Instant bidDeadline,
        long publicitySeconds,
        String evaluationRule,
        LotStatus status,
        Instant publishedAt,
        Instant openedAt,
        Instant evaluatedAt,
        Instant publicityEndAt,
        Instant awardedAt,
        Instant archivedAt,
        Long candidateBidId,
        Long candidateSupplierOrgId,
        Long candidatePriceCents,
        Long awardedBidId,
        Long awardedSupplierOrgId,
        Long awardPriceCents,
        String failureReason,
        long version,
        Instant createdAt,
        Instant updatedAt) {
}
