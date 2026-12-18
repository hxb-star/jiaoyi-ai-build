package com.jiaoyi.evaluation;

import java.time.Instant;

/**
 * Facts presented to the deterministic evaluator, captured at opening.
 * payloadValid=false means the envelope could not be decrypted into a legal promise.
 */
public record OpeningCandidate(
        long bidId,
        long supplierOrgId,
        Long priceCents,
        boolean payloadValid,
        String invalidReason,
        Instant submittedAt) {
}
