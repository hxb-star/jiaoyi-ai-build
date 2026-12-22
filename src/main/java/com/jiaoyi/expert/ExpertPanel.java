package com.jiaoyi.expert;

import java.util.List;

/**
 * 专家面板配置结果，指定复核专家与评分专家。
 *
 * @param lotId 标段 ID
 * @param reviewerUserId 复核专家的用户 ID；未配置时为 null
 * @param scorerUserIds 评分专家用户 ID 列表，按配置顺序保存
 */
public record ExpertPanel(long lotId, Long reviewerUserId, List<Long> scorerUserIds) {
}
