package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 监管对账批次表（reconciliation_batch）实体。 */
@TableName("reconciliation_batch")
public class ReconciliationBatchEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String channel;
    private Instant asOf;
    private Long createdBy;
    private Instant createdAt;
    private Integer totalInternal;
    private Integer totalExternal;
    private Integer matchedCount;
    private Integer diffCount;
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
