package com.jiaoyi.evaluation;

/**
 * 标段自动评审结果摘要，用于调用方判断本次处理结果及是否发生状态迁移。
 *
 * @param lotId 标段 ID
 * @param status 处理后的标段状态编码
 * @param transitioned 本次调用是否实际触发了状态迁移；幂等重试时为 false
 * @param winnerBidId 中标候选人的投标记录 ID；流标时为 null
 * @param winnerSupplierOrgId 中标候选人的供应商组织 ID；流标时为 null
 * @param winningPriceCents 中标候选人报价（分）；流标时为 null
 * @param failureReason 流标原因；产生候选人或未进入终态时为 null
 */
public record EvaluationSummary(
        long lotId,
        String status,
        boolean transitioned,
        Long winnerBidId,
        Long winnerSupplierOrgId,
        Long winningPriceCents,
        String failureReason) {
}
