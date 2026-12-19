package com.jiaoyi.supervision;

import java.time.Instant;

/** 监管标段台账行。 */
public record SupervisionLotView(
        long lotId,
        long projectId,
        String projectNo,
        String projectName,
        String lotName,
        String purchaserOrgName,
        String regionCode,
        String status,
        String evaluationRule,
        long maxPriceCents,
        long bidBondCents,
        Instant bidDeadline,
        Instant createdAt,
        Instant publicityEndAt,
        Instant awardedAt,
        Instant archivedAt,
        String awardedSupplierName,
        Long awardPriceCents,
        int activeBondCount,
        long activeBondAmountCents,
        int blockingCaseCount,
        String expertReviewStatus,
        Integer expertReviewRound) {
}
