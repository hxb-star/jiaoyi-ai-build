package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 审计日志表（audit_log）实体。
 * 按 seq 顺序以哈希链方式记录关键业务操作，用于追溯操作与校验数据是否被篡改。
 */
@TableName("audit_log")
public class AuditLogEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 审计序号，全局单调递增且唯一。 */
    private Long seq;
    /** 事件发生时间（UTC）。 */
    private Instant occurredAt;
    /** 操作人用户 ID，系统或匿名操作时可为空。 */
    private Long actorId;
    /** 操作人用户名（冗余快照，便于追溯）。 */
    private String actorUsername;
    /** 操作动作编码，如 BID_SEALED、BID_WITHDRAWN。 */
    private String action;
    /** 关联实体类型，如 LOT、BID、PROJECT。 */
    private String entityType;
    /** 关联实体主键 ID。 */
    private Long entityId;
    /** 操作明细 JSON。 */
    private String detailsJson;
    /** 前一条审计记录的 entry_hash，构成哈希链。 */
    private String prevHash;
    /** 本条记录的哈希，用于链式校验。 */
    private String entryHash;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSeq() {
        return seq;
    }

    public void setSeq(Long seq) {
        this.seq = seq;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public String getActorUsername() {
        return actorUsername;
    }

    public void setActorUsername(String actorUsername) {
        this.actorUsername = actorUsername;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getEntityType() {
        return entityType;
    }

    public void setEntityType(String entityType) {
        this.entityType = entityType;
    }

    public Long getEntityId() {
        return entityId;
    }

    public void setEntityId(Long entityId) {
        this.entityId = entityId;
    }

    public String getDetailsJson() {
        return detailsJson;
    }

    public void setDetailsJson(String detailsJson) {
        this.detailsJson = detailsJson;
    }

    public String getPrevHash() {
        return prevHash;
    }

    public void setPrevHash(String prevHash) {
        this.prevHash = prevHash;
    }

    public String getEntryHash() {
        return entryHash;
    }

    public void setEntryHash(String entryHash) {
        this.entryHash = entryHash;
    }
}
