package com.jiaoyi.bid;

import java.time.Instant;

public record BidReceipt(
        long bidId,
        long lotId,
        int versionNo,
        String ciphertextSha256,
        Instant submittedAt) {
}
