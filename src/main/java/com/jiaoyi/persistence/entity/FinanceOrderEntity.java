package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 担保订单表（finance_order）实体，不在实体中映射数据库生成列 pending_guard。 */
@TableName("finance_order")
public class FinanceOrderEntity {

    /** 担保订单主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 担保订单业务编号（唯一，以 FO- 开头）。 */
    private String orderNo;
    /** 所属担保记录 ID。 */
    private Long bondId;
    /** 订单用途编码：ACTIVATE、REFUND、RELEASE 或 FORFEIT。 */
    private String purpose;
    /** 处理该订单的外部通道编码：PAY 或 BANK。 */
    private String channel;
    /** 订单金额（分）。 */
    private Long amountCents;
    /** 订单状态编码：PENDING、SUCCEEDED 或 FAILED。 */
    private String status;
    /** 创建该订单的用户 ID；系统补偿结算记录为项目创建人。 */
    private Long createdBy;
    /** 创建时间（UTC）。 */
    private Instant createdAt;
    /** 最后更新时间（UTC）。 */
    private Instant updatedAt;
    /** 订单进入成功或失败终态的时间（UTC）；待处理时为 null。 */
    private Instant completedAt;
    /** 外部通道返回的交易流水号；尚未返回时为 null。 */
    private String externalTradeNo;
    /** 订单失败原因；成功或待处理时为 null。 */
    private String failureReason;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public Long getBondId() {
        return bondId;
    }

    public void setBondId(Long bondId) {
        this.bondId = bondId;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public Long getAmountCents() {
        return amountCents;
    }

    public void setAmountCents(Long amountCents) {
        this.amountCents = amountCents;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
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

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public String getExternalTradeNo() {
        return externalTradeNo;
    }

    public void setExternalTradeNo(String externalTradeNo) {
        this.externalTradeNo = externalTradeNo;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }
}
