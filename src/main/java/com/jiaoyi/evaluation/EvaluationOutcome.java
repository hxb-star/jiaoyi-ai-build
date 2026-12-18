package com.jiaoyi.evaluation;

import java.util.List;

public record EvaluationOutcome(
        String ruleCode,
        List<EvaluationDecision> decisions,
        Long winnerBidId,
        Long winnerSupplierOrgId,
        Long winningPriceCents,
        String failureReason) {
}
