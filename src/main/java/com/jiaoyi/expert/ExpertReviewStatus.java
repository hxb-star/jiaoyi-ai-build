package com.jiaoyi.expert;

/** 专家评审轮次状态：READY 才能复核，RETURNED 产生下一轮，CONFIRMED 后进入 EVALUATED。 */
public enum ExpertReviewStatus {
    PENDING,
    READY,
    RETURNED,
    CONFIRMED
}
