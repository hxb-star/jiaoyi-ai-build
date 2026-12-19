package com.jiaoyi.expert;

/** 单个专家对单个有效投标的评分输入。 */
public record ScoreInput(Long bidId, Integer score) {
}
