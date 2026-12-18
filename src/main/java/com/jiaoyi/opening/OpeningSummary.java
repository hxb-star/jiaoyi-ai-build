package com.jiaoyi.opening;

import java.time.Instant;

public record OpeningSummary(
        long lotId,
        String status,
        boolean transitioned,
        Instant openedAt,
        int sealedBids,
        int decrypted,
        int invalid) {
}
