package com.jiaoyi.finance;

/** 对账逐笔差异结果，持久化在批次 items_json 中。 */
public record ReconciliationItem(
        String orderNo,
        String classification,
        String internalStatus,
        String externalStatus,
        Long internalAmountCents,
        Long externalAmountCents,
        String externalTradeNo,
        String detail) {
}
