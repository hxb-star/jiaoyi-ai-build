package com.jiaoyi.finance;

/** 投标担保类型：现金保证金走支付通道，银行保函走银行通道。 */
public enum BondType {
    CASH,
    GUARANTEE;

    public FinanceChannel channel() {
        return this == CASH ? FinanceChannel.PAY : FinanceChannel.BANK;
    }
}
