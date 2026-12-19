package com.jiaoyi.expert;

import java.time.Instant;

/** 专家评审轮次领域对象。 */
public record ExpertReview(
        long id,
        long lotId,
        int roundNo,
        ExpertReviewStatus status,
        String returnReason,
        Long reviewedBy,
        Instant reviewedAt,
        Instant createdAt,
        Instant updatedAt) {
}
