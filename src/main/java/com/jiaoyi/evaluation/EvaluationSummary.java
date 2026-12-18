package com.jiaoyi.evaluation;

public record EvaluationSummary(
        long lotId,
        String status,
        boolean transitioned,
        Long winnerBidId,
        Long winnerSupplierOrgId,
        Long winningPriceCents,
        String failureReason) {
}
