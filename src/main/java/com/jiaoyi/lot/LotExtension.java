package com.jiaoyi.lot;

import java.time.Instant;
import java.util.List;

/** 标段扩展配置：投标担保金额与专家评审面板。 */
public record LotExtension(
        long lotId,
        long bidBondCents,
        Long expertReviewerUserId,
        List<Long> expertScorerIds,
        Instant createdAt,
        Instant updatedAt) {
}
