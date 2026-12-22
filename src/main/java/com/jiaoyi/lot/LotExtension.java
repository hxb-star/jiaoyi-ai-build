package com.jiaoyi.lot;

import java.time.Instant;
import java.util.List;

/**
 * 标段扩展配置：投标担保金额与专家评审面板。
 *
 * @param lotId 标段 ID，与标段主键一一对应
 * @param bidBondCents 投标担保金额（分）；0 表示无需担保
 * @param expertReviewerUserId 复核专家的用户 ID；未配置时为 null
 * @param expertScorerIds 评分专家用户 ID 列表；未配置时为空列表
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
public record LotExtension(
        long lotId,
        long bidBondCents,
        Long expertReviewerUserId,
        List<Long> expertScorerIds,
        Instant createdAt,
        Instant updatedAt) {
}
