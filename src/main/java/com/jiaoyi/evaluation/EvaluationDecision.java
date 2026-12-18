package com.jiaoyi.evaluation;

public record EvaluationDecision(
        long bidId,
        long supplierOrgId,
        Long priceCents,
        boolean valid,
        String reason,
        Integer rankNo) {
}
