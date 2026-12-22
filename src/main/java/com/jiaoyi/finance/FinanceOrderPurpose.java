package com.jiaoyi.finance;

/** 担保订单用途。 */
public enum FinanceOrderPurpose {
    /** 激活：申请担保后向通道发起，使担保(FinanceBondEntity)由 PENDING 转为 ACTIVE */
    ACTIVATE,
    /** 退还：现金保证金（CASH）的结算方式，将资金退回供应商 */
    REFUND,
    /** 解除：银行保函（GUARANTEE）的结算方式，向银行发起保函解除 */
    RELEASE,
    /** 没收：中标供应商违约时，采购人发起没收其担保 */
    FORFEIT
}
