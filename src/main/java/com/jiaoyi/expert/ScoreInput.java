package com.jiaoyi.expert;

/**
 * 单个专家对单个有效投标的评分输入。
 *
 * @param bidId 被评分投标的记录 ID
 * @param score 专家评分（0～100 分的整数）
 */
public record ScoreInput(Long bidId, Integer score) {
}
