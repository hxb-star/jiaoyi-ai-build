package com.jiaoyi.evaluation;

import java.time.Instant;

public record EvaluationResult(
        long id,
        long lotId,
        long bidId,
        long supplierOrgId,
        String outcome,
        Long priceCents,
        String reason,
        Integer rankNo,
        Instant evaluatedAt) {

    public boolean valid() {
        return "VALID".equals(outcome);
    }
}
