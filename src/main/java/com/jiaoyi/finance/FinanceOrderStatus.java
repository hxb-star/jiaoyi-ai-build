package com.jiaoyi.finance;

/** 担保订单状态。 */
public enum FinanceOrderStatus {
    /** 待处理：订单已创建，等待外部通道回调确认 */
    PENDING,
    /** 成功：外部通道处理成功，担保状态随之迁移 */
    SUCCEEDED,
    /** 失败：外部通道处理失败，订单终止 */
    FAILED
}
