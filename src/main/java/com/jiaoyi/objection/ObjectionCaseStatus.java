package com.jiaoyi.objection;

/** 案件状态：OPEN/UPHELD 持续阻断定标，只有 REJECTED 解除阻断。 */
public enum ObjectionCaseStatus {
    OPEN,
    REJECTED,
    UPHELD
}
