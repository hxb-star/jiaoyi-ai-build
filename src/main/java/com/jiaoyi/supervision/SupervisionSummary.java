package com.jiaoyi.supervision;

import java.util.Map;

/**
 * 监管总览统计。
 *
 * @param totalLots 标段总数
 * @param lotsByStatus 各标段状态及对应数量，包含所有枚举状态的零值项
 * @param totalMaxPriceCents 所有标段最高限价合计（分）
 * @param activeBonds 当前已生效的担保笔数
 * @param activeBondAmountCents 当前已生效担保的金额合计（分）
 * @param blockingCases 状态为 OPEN 或 UPHELD、正在阻断定标的案件总数
 * @param readyExpertReviews 等待复核的专家评审轮次数
 * @param awardedLots 已定标的标段数（含后续已归档标段）
 */
public record SupervisionSummary(
        long totalLots,
        Map<String, Long> lotsByStatus,
        long totalMaxPriceCents,
        long activeBonds,
        long activeBondAmountCents,
        long blockingCases,
        long readyExpertReviews,
        long awardedLots) {
}
