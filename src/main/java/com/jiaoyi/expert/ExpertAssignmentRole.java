package com.jiaoyi.expert;

/**
 * 当前调用者在专家评审中的身份。
 */
public enum ExpertAssignmentRole {
    /** 评分专家：为本轮全部有效投标打分，仅可见自己的评分 */
    SCORER,
    /** 复核专家：全部评分为齐后可确认或退回重评 */
    REVIEWER,
    /** 采购人：标段所属项目的采购负责人 */
    PURCHASER,
    /** 监管人员：可查看全部专家评分 */
    SUPERVISOR
}
