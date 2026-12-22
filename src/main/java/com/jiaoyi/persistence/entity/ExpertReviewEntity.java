package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 专家评审轮次表（expert_review）实体，不映射数据库生成列 active_guard。 */
@TableName("expert_review")
public class ExpertReviewEntity {

    /** 评审轮次记录主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属标段 ID。 */
    private Long lotId;
    /** 评审轮次号，同一标段内从 1 开始递增且唯一。 */
    private Integer roundNo;
    /** 轮次状态编码：PENDING、READY、RETURNED 或 CONFIRMED。 */
    private String status;
    /** 复核退回原因；未退回时为 null。 */
    private String returnReason;
    /** 执行复核确认或退回的专家用户 ID；尚未复核时为 null。 */
    private Long reviewedBy;
    /** 复核确认或退回时间（UTC）；尚未复核时为 null。 */
    private Instant reviewedAt;
    /** 轮次创建时间（UTC）。 */
    private Instant createdAt;
    /** 最后更新时间（UTC）。 */
    private Instant updatedAt;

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

    public Integer getRoundNo() {
        return roundNo;
    }

    public void setRoundNo(Integer roundNo) {
        this.roundNo = roundNo;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReturnReason() {
        return returnReason;
    }

    public void setReturnReason(String returnReason) {
        this.returnReason = returnReason;
    }

    public Long getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(Long reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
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
