package com.jiaoyi.finance;

/** 投标担保状态机。 */
public enum BondStatus {
    /** 待激活：担保已申请，激活订单尚未完成 */
    PENDING,
    /** 已生效：激活成功，可用于投标并在定标/归档后结算 */
    ACTIVE,
    /** 已解除：退还现金保证金或解除银行保函（未中标、终止采购或归档时结算） */
    RELEASED,
    /** 已没收：中标供应商违约，保证金被没收 */
    FORFEITED,
    /** 激活失败：担保未能生效（如外部通道处理失败） */
    FAILED
}
