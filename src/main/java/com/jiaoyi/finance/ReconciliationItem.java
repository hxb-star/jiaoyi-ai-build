package com.jiaoyi.finance;

/**
 * 对账逐笔结果，持久化在批次 items_json 中。
 *
 * @param orderNo 内部或外部订单编号
 * @param classification 差异分类：MATCHED、INTERNAL_ONLY、EXTERNAL_ONLY、AMOUNT_MISMATCH 或 STATUS_MISMATCH
 * @param internalStatus 内部订单状态编码；仅外部有记录时为 null
 * @param externalStatus 外部对账单状态编码；仅内部有记录时为 null
 * @param internalAmountCents 内部订单金额（分）；仅外部有记录时为 null
 * @param externalAmountCents 外部对账单金额（分）；仅内部有记录时为 null
 * @param externalTradeNo 外部通道交易流水号；无对应记录或未返回时为 null
 * @param detail 面向人工核查的差异或一致说明
 */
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
