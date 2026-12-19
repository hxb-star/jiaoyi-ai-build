package com.jiaoyi.auth;

public enum Role {
    PURCHASER,
    SUPPLIER,
    SUPERVISOR,
    /** 评审专家：可由采购人在草稿阶段分配为评分人或复核人。 */
    EXPERT
}
