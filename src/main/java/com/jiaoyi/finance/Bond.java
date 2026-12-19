package com.jiaoyi.finance;

import java.time.Instant;

/** 投标担保领域对象。 */
public record Bond(
        long id,
        String bondNo,
        long lotId,
        long supplierOrgId,
        BondType bondType,
        long amountCents,
        BondStatus status,
        FinanceChannel channel,
        Instant validUntil,
        long createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant activatedAt,
        Instant closedAt,
        String settlementReason) {
}
