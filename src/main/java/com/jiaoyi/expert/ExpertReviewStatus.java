package com.jiaoyi.expert;

/** 专家评审轮次状态：READY 才能复核，RETURNED 产生下一轮，CONFIRMED 后进入 EVALUATED。 */
public enum ExpertReviewStatus {
    /** 待评分：本轮已建立，等待评分专家提交评分。 */
    PENDING,
    /** 待复核：评分已收齐，等待复核专家确认或退回。 */
    READY,
    /** 已退回：复核要求重新评分，本轮结束并产生下一轮。 */
    RETURNED,
    /** 已确认：复核通过，评审结论生效并推进标段状态。 */
    CONFIRMED
}
