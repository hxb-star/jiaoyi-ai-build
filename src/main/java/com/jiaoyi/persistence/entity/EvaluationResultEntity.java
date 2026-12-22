package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 评审结果表（evaluation_result）实体。
 * 保存每个投标的评审结论与排名，每个（标段，投标）唯一一条。
 */
@TableName("evaluation_result")
public class EvaluationResultEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 标段 ID。 */
    private Long lotId;
    /** 投标记录 ID。 */
    private Long bidId;
    /** 供应商组织 ID。 */
    private Long supplierOrgId;
    /** 评审结论：VALID（有效）或 INVALID（无效）。 */
    private String outcome;
    /** 参与评审的报价（分），无效时可为空。 */
    private Long priceCents;
    /** 评审原因说明：无效或落选原因、专家评分汇总等，可为 null。 */
    private String reason;
    /** 排名序号，从 1 开始，可为空。 */
    private Integer rankNo;
    /** 评审时间（UTC）。 */
    private Instant evaluatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public Long getBidId() {
        return bidId;
    }

    public void setBidId(Long bidId) {
        this.bidId = bidId;
    }

    public Long getSupplierOrgId() {
        return supplierOrgId;
    }

    public void setSupplierOrgId(Long supplierOrgId) {
        this.supplierOrgId = supplierOrgId;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public Long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(Long priceCents) {
        this.priceCents = priceCents;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Integer getRankNo() {
        return rankNo;
    }

    public void setRankNo(Integer rankNo) {
        this.rankNo = rankNo;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }
}
