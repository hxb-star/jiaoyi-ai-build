package com.jiaoyi.bid;

import java.time.Instant;

public record Bid(
        long id,
        long lotId,
        long supplierOrgId,
        BidStatus status,
        int currentVersion,
        Instant createdAt,
        Instant updatedAt) {
}
