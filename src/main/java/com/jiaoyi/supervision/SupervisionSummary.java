package com.jiaoyi.supervision;

import java.util.Map;

/** 监管总览统计。 */
public record SupervisionSummary(
        long totalLots,
        Map<String, Long> lotsByStatus,
        long totalMaxPriceCents,
        long activeBonds,
        long activeBondAmountCents,
        long blockingCases,
        long readyExpertReviews,
        long awardedLots) {
}
