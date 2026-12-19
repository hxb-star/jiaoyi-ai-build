package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 标段扩展表（lot_extension）实体：投标担保金额与专家面板。 */
@TableName("lot_extension")
public class LotExtensionEntity {

    @TableId(type = IdType.INPUT)
    private Long lotId;
    private Long bidBondCents;
    private Long expertReviewerUserId;
    private String expertScorerIds;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public Long getBidBondCents() {
        return bidBondCents;
    }

    public void setBidBondCents(Long bidBondCents) {
        this.bidBondCents = bidBondCents;
    }

    public Long getExpertReviewerUserId() {
        return expertReviewerUserId;
    }

    public void setExpertReviewerUserId(Long expertReviewerUserId) {
        this.expertReviewerUserId = expertReviewerUserId;
    }

    public String getExpertScorerIds() {
        return expertScorerIds;
    }

    public void setExpertScorerIds(String expertScorerIds) {
        this.expertScorerIds = expertScorerIds;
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
