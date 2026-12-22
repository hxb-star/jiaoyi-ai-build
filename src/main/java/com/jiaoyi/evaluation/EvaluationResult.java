package com.jiaoyi.evaluation;

import java.time.Instant;

/**
 * 已持久化的单个投标评审结果。
 *
 * @param id 评审结果记录主键
 * @param lotId 所属标段 ID
 * @param bidId 投标记录 ID
 * @param supplierOrgId 投标供应商组织 ID
 * @param outcome 评审结论编码：VALID（有效）或 INVALID（无效）
 * @param priceCents 参与评审的报价（分）；无效时可为 null
 * @param reason 评审原因说明，如无效或落选原因、专家评分汇总；可为 null
 * @param rankNo 有效投标的排名（从 1 开始）；无效时可为 null
 * @param evaluatedAt 评审完成时间（UTC）
 */
public record EvaluationResult(
        long id,
        long lotId,
        long bidId,
        long supplierOrgId,
        String outcome,
        Long priceCents,
        String reason,
        Integer rankNo,
        Instant evaluatedAt) {

    public boolean valid() {
        return "VALID".equals(outcome);
    }
}
