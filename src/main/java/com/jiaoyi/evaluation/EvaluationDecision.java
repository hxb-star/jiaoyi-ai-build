package com.jiaoyi.evaluation;

/**
 * 单个投标的评审结论。
 *
 * @param bidId 投标记录 ID
 * @param supplierOrgId 投标供应商组织 ID
 * @param priceCents 参与评审的报价（分）；载荷无效时可为 null
 * @param valid 是否为有效投标
 * @param reason 无效原因；有效时为 null
 * @param rankNo 有效投标按规则排序后的名次（从 1 开始）；无效时为 null
 */
public record EvaluationDecision(
        long bidId,
        long supplierOrgId,
        Long priceCents,
        boolean valid,
        String reason,
        Integer rankNo) {
}
