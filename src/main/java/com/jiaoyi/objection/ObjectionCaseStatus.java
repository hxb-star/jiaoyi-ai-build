package com.jiaoyi.objection;

/** 案件状态：OPEN/UPHELD 持续阻断定标，只有 REJECTED 解除阻断。 */
public enum ObjectionCaseStatus {
    /** 待处理：案件已提交且尚未决定，阻断定标。 */
    OPEN,
    /** 已驳回：异议或投诉不成立，解除定标阻断。 */
    REJECTED,
    /** 已成立：异议或投诉成立，持续阻断定标，可据此终止采购并流标。 */
    UPHELD
}
