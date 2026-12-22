package com.jiaoyi.supervision;

import java.time.Instant;

/**
 * 监管标段台账行，汇总项目、标段、担保、案件及专家评审状态。
 *
 * @param lotId 标段 ID
 * @param projectId 所属项目 ID
 * @param projectNo 项目编号
 * @param projectName 项目名称
 * @param lotName 标段名称
 * @param purchaserOrgName 采购人组织名称
 * @param regionCode 所属行政区划代码
 * @param status 标段状态编码
 * @param evaluationRule 评审规则编码
 * @param maxPriceCents 最高限价（分）
 * @param bidBondCents 投标担保金额（分）
 * @param bidDeadline 投标截止时间（UTC）
 * @param createdAt 标段创建时间（UTC）
 * @param publicityEndAt 公示结束时间（UTC）；未进入公示时为 null
 * @param awardedAt 定标时间（UTC）；未定标时为 null
 * @param archivedAt 归档时间（UTC）；未归档时为 null
 * @param awardedSupplierName 中标供应商名称；未定标时为 null
 * @param awardPriceCents 中标价（分）；未定标时为 null
 * @param activeBondCount 当前已生效的担保笔数
 * @param activeBondAmountCents 当前已生效担保的金额合计（分）
 * @param blockingCaseCount 状态为 OPEN 或 UPHELD、正在阻断定标的案件数
 * @param expertReviewStatus 活动轮次或最近一轮专家评审的状态编码；不适用或尚无轮次时为 null
 * @param expertReviewRound 活动轮次或最近一轮专家评审的轮次号；不适用或尚无轮次时为 null
 */
public record SupervisionLotView(
        long lotId,
        long projectId,
        String projectNo,
        String projectName,
        String lotName,
        String purchaserOrgName,
        String regionCode,
        String status,
        String evaluationRule,
        long maxPriceCents,
        long bidBondCents,
        Instant bidDeadline,
        Instant createdAt,
        Instant publicityEndAt,
        Instant awardedAt,
        Instant archivedAt,
        String awardedSupplierName,
        Long awardPriceCents,
        int activeBondCount,
        long activeBondAmountCents,
        int blockingCaseCount,
        String expertReviewStatus,
        Integer expertReviewRound) {
}
