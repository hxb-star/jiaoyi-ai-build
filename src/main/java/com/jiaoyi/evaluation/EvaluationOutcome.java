package com.jiaoyi.evaluation;

import java.util.List;

/**
 * 一个标段的完整评审输出，包含逐笔结论及最终中标候选人。
 *
 * @param ruleCode 本次评审使用的规则编码，如 LOWEST_PRICE_V1
 * @param decisions 每个投标的评审结论列表
 * @param winnerBidId 中标候选人的投标记录 ID；无有效投标时为 null
 * @param winnerSupplierOrgId 中标候选人的供应商组织 ID；无有效投标时为 null
 * @param winningPriceCents 中标候选人报价（分）；无有效投标时为 null
 * @param failureReason 流标原因；产生中标候选人时为 null
 */
public record EvaluationOutcome(
        String ruleCode,
        List<EvaluationDecision> decisions,
        Long winnerBidId,
        Long winnerSupplierOrgId,
        Long winningPriceCents,
        String failureReason) {
}
