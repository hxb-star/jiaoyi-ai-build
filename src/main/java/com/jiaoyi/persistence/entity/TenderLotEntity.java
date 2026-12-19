package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 标段表（tender_lot）实体。
 * 投标、开标、评审、定标的最小业务单位；第一阶段每个项目只有一个标段。
 */
@TableName("tender_lot")
public class TenderLotEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目 ID。 */
    private Long projectId;
    /** 标段编号，项目内唯一（第一阶段固定为 01）。 */
    private String lotNo;
    /** 标段名称。 */
    private String name;
    /** 最高限价（分）。 */
    private Long maxPriceCents;
    /** 投标截止时间（UTC）。 */
    private Instant bidDeadline;
    /** 中标候选人公示时长（秒）。 */
    private Long publicitySeconds;
    /** 评审规则编码，当前支持 LOWEST_PRICE_V1（最低价法）。 */
    private String evaluationRule;
    /** 标段状态，取值见 {@link com.jiaoyi.lot.LotStatus}。 */
    private String status;
    /** 发布时间（UTC）。 */
    private Instant publishedAt;
    /** 开标时间（UTC）。 */
    private Instant openedAt;
    /** 评审完成时间（UTC）。 */
    private Instant evaluatedAt;
    /** 公示结束时间（UTC）。 */
    private Instant publicityEndAt;
    /** 定标时间（UTC）。 */
    private Instant awardedAt;
    /** 归档时间（UTC）。 */
    private Instant archivedAt;
    /** 中标候选人的投标记录 ID。 */
    private Long candidateBidId;
    /** 中标候选人的供应商组织 ID。 */
    private Long candidateSupplierOrgId;
    /** 中标候选人报价（分）。 */
    private Long candidatePriceCents;
    /** 最终中标的投标记录 ID。 */
    private Long awardedBidId;
    /** 最终中标的供应商组织 ID。 */
    private Long awardedSupplierOrgId;
    /** 最终中标价（分）。 */
    private Long awardPriceCents;
    /** 流标或失败原因。 */
    private String failureReason;
    /** 状态迁移版本号，每次状态更新递增。 */
    private Long version;
    /** 创建时间（UTC）。 */
    private Instant createdAt;
    /** 最后更新时间（UTC）。 */
    private Instant updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getLotNo() {
        return lotNo;
    }

    public void setLotNo(String lotNo) {
        this.lotNo = lotNo;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getMaxPriceCents() {
        return maxPriceCents;
    }

    public void setMaxPriceCents(Long maxPriceCents) {
        this.maxPriceCents = maxPriceCents;
    }

    public Instant getBidDeadline() {
        return bidDeadline;
    }

    public void setBidDeadline(Instant bidDeadline) {
        this.bidDeadline = bidDeadline;
    }

    public Long getPublicitySeconds() {
        return publicitySeconds;
    }

    public void setPublicitySeconds(Long publicitySeconds) {
        this.publicitySeconds = publicitySeconds;
    }

    public String getEvaluationRule() {
        return evaluationRule;
    }

    public void setEvaluationRule(String evaluationRule) {
        this.evaluationRule = evaluationRule;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(Instant openedAt) {
        this.openedAt = openedAt;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }

    public Instant getPublicityEndAt() {
        return publicityEndAt;
    }

    public void setPublicityEndAt(Instant publicityEndAt) {
        this.publicityEndAt = publicityEndAt;
    }

    public Instant getAwardedAt() {
        return awardedAt;
    }

    public void setAwardedAt(Instant awardedAt) {
        this.awardedAt = awardedAt;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public Long getCandidateBidId() {
        return candidateBidId;
    }

    public void setCandidateBidId(Long candidateBidId) {
        this.candidateBidId = candidateBidId;
    }

    public Long getCandidateSupplierOrgId() {
        return candidateSupplierOrgId;
    }

    public void setCandidateSupplierOrgId(Long candidateSupplierOrgId) {
        this.candidateSupplierOrgId = candidateSupplierOrgId;
    }

    public Long getCandidatePriceCents() {
        return candidatePriceCents;
    }

    public void setCandidatePriceCents(Long candidatePriceCents) {
        this.candidatePriceCents = candidatePriceCents;
    }

    public Long getAwardedBidId() {
        return awardedBidId;
    }

    public void setAwardedBidId(Long awardedBidId) {
        this.awardedBidId = awardedBidId;
    }

    public Long getAwardedSupplierOrgId() {
        return awardedSupplierOrgId;
    }

    public void setAwardedSupplierOrgId(Long awardedSupplierOrgId) {
        this.awardedSupplierOrgId = awardedSupplierOrgId;
    }

    public Long getAwardPriceCents() {
        return awardPriceCents;
    }

    public void setAwardPriceCents(Long awardPriceCents) {
        this.awardPriceCents = awardPriceCents;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
