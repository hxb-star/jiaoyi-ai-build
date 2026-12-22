package com.jiaoyi.lot;

import java.time.Instant;

/**
 * 标段领域对象，是投标、开标、评审、定标和归档的最小业务单位。
 *
 * @param id 标段主键
 * @param projectId 所属项目 ID
 * @param lotNo 标段编号，项目内唯一（第一阶段固定为 01）
 * @param name 标段名称
 * @param maxPriceCents 最高限价（分）
 * @param bidDeadline 投标截止时间（UTC）
 * @param publicitySeconds 中标候选人公示时长（秒）
 * @param evaluationRule 评审规则编码，如 LOWEST_PRICE_V1、EXPERT_SCORE_V1
 * @param status 当前生命周期状态
 * @param publishedAt 发布时间（UTC）；未发布时为 null
 * @param openedAt 开标时间（UTC）；未开标时为 null
 * @param evaluatedAt 评审完成时间（UTC）；未完成评审时为 null
 * @param publicityEndAt 公示结束时间（UTC）；未进入公示时为 null
 * @param awardedAt 定标时间（UTC）；未定标时为 null
 * @param archivedAt 归档时间（UTC）；未归档时为 null
 * @param candidateBidId 中标候选人的投标记录 ID；尚未产生时为 null
 * @param candidateSupplierOrgId 中标候选人的供应商组织 ID；尚未产生时为 null
 * @param candidatePriceCents 中标候选人报价（分）；尚未产生时为 null
 * @param awardedBidId 最终中标的投标记录 ID；未定标时为 null
 * @param awardedSupplierOrgId 最终中标的供应商组织 ID；未定标时为 null
 * @param awardPriceCents 最终中标价（分）；未定标时为 null
 * @param failureReason 流标或失败原因；非流标或失败状态时为 null
 * @param version 状态迁移版本号，每次状态更新递增
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
public record TenderLot(
        long id,
        long projectId,
        String lotNo,
        String name,
        long maxPriceCents,
        Instant bidDeadline,
        long publicitySeconds,
        String evaluationRule,
        LotStatus status,
        Instant publishedAt,
        Instant openedAt,
        Instant evaluatedAt,
        Instant publicityEndAt,
        Instant awardedAt,
        Instant archivedAt,
        Long candidateBidId,
        Long candidateSupplierOrgId,
        Long candidatePriceCents,
        Long awardedBidId,
        Long awardedSupplierOrgId,
        Long awardPriceCents,
        String failureReason,
        long version,
        Instant createdAt,
        Instant updatedAt) {
}
