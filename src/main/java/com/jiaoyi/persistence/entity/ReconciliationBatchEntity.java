package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 监管对账批次表（reconciliation_batch）实体。 */
@TableName("reconciliation_batch")
public class ReconciliationBatchEntity {

    /** 对账批次主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 被对账的通道编码：PAY 或 BANK。 */
    private String channel;
    /** 对账基准时间（UTC）。 */
    private Instant asOf;
    /** 提交该批次的监管用户 ID。 */
    private Long createdBy;
    /** 批次创建时间（UTC）。 */
    private Instant createdAt;
    /** 内部订单总笔数。 */
    private Integer totalInternal;
    /** 外部对账单总笔数。 */
    private Integer totalExternal;
    /** 对账一致的笔数。 */
    private Integer matchedCount;
    /** 存在差异的笔数。 */
    private Integer diffCount;
    /** 逐笔对账结果列表序列化后的 JSON。 */
    private String itemsJson;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public Instant getAsOf() {
        return asOf;
    }

    public void setAsOf(Instant asOf) {
        this.asOf = asOf;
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

    public Integer getTotalInternal() {
        return totalInternal;
    }

    public void setTotalInternal(Integer totalInternal) {
        this.totalInternal = totalInternal;
    }

    public Integer getTotalExternal() {
        return totalExternal;
    }

    public void setTotalExternal(Integer totalExternal) {
        this.totalExternal = totalExternal;
    }

    public Integer getMatchedCount() {
        return matchedCount;
    }

    public void setMatchedCount(Integer matchedCount) {
        this.matchedCount = matchedCount;
    }

    public Integer getDiffCount() {
        return diffCount;
    }

    public void setDiffCount(Integer diffCount) {
        this.diffCount = diffCount;
    }

    public String getItemsJson() {
        return itemsJson;
    }

    public void setItemsJson(String itemsJson) {
        this.itemsJson = itemsJson;
    }
}
