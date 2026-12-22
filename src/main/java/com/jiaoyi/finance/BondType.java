package com.jiaoyi.finance;

/** 投标担保类型：现金保证金走支付通道，银行保函走银行通道。 */
public enum BondType {
    /** 现金保证金，通过支付通道（PAY）缴纳和退还。 */
    CASH,
    /** 银行保函，通过银行通道（BANK）激活、解除或没收。 */
    GUARANTEE;

    public FinanceChannel channel() {
        return this == CASH ? FinanceChannel.PAY : FinanceChannel.BANK;
    }
}
