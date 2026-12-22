package com.jiaoyi.expert;

import java.time.Instant;

/**
 * 专家评审轮次领域对象，记录一轮独立评分的状态与复核结果。
 *
 * @param id 评审轮次记录主键
 * @param lotId 所属标段 ID
 * @param roundNo 评审轮次号，从 1 开始递增
 * @param status 当前轮次状态
 * @param returnReason 复核退回原因；未退回时为 null
 * @param reviewedBy 执行复核确认或退回的专家用户 ID；尚未复核时为 null
 * @param reviewedAt 复核确认或退回时间（UTC）；尚未复核时为 null
 * @param createdAt 轮次创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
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
