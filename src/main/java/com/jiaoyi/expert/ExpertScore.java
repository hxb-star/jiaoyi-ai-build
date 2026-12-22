package com.jiaoyi.expert;

import java.time.Instant;

/**
 * 专家评分领域对象，记录某位评分专家对某个有效投标给出的分数。
 *
 * @param id 评分记录主键
 * @param lotId 所属标段 ID
 * @param roundNo 所属评审轮次号
 * @param expertUserId 评分专家用户 ID
 * @param bidId 被评分投标的记录 ID
 * @param score 专家评分（0～100 分）
 * @param submittedAt 评分提交时间（UTC）
 */
public record ExpertScore(
        long id,
        long lotId,
        int roundNo,
        long expertUserId,
        long bidId,
        int score,
        Instant submittedAt) {
}
