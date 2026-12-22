package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 专家评分表（expert_score）实体，同一轮同一专家对同一投标只能一条。 */
@TableName("expert_score")
public class ExpertScoreEntity {

    /** 评分记录主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属标段 ID。 */
    private Long lotId;
    /** 所属评审轮次号。 */
    private Integer roundNo;
    /** 评分专家用户 ID。 */
    private Long expertUserId;
    /** 被评分投标的记录 ID。 */
    private Long bidId;
    /** 专家评分（0～100 分）。 */
    private Integer score;
    /** 评分提交时间（UTC）。 */
    private Instant submittedAt;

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

    public Long getExpertUserId() {
        return expertUserId;
    }

    public void setExpertUserId(Long expertUserId) {
        this.expertUserId = expertUserId;
    }

    public Long getBidId() {
        return bidId;
    }

    public void setBidId(Long bidId) {
        this.bidId = bidId;
    }

    public Integer getScore() {
        return score;
    }

    public void setScore(Integer score) {
        this.score = score;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }
}
