package com.jiaoyi.expert;

import java.time.Instant;

/** 专家评分领域对象。 */
public record ExpertScore(
        long id,
        long lotId,
        int roundNo,
        long expertUserId,
        long bidId,
        int score,
        Instant submittedAt) {
}
