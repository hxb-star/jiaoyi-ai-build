package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 标段扩展表（lot_extension）实体：投标担保金额与专家面板。 */
@TableName("lot_extension")
public class LotExtensionEntity {

    /** 标段 ID，与 tender_lot 主键一一对应 */
    @TableId(type = IdType.INPUT)
    private Long lotId;
    /** 投标担保（保证金）金额，单位：分 */
    private Long bidBondCents;
    /** 专家评审组长（复核人）用户 ID，可为空 */
    private Long expertReviewerUserId;
    /** 专家评分人用户 ID 列表，以英文逗号分隔存储 */
    private String expertScorerIds;
    /** 创建时间（UTC） */
    private Instant createdAt;
    /** 最后更新时间（UTC） */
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
