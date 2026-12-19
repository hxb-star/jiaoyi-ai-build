package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 标段归档记录表（archive_record）实体。
 * 保存标段归档时的完整快照及哈希校验信息，每个标段最多一条记录，主键即标段 ID。
 */
@TableName("archive_record")
public class ArchiveRecordEntity {

    /** 标段 ID（主键，同时外键关联 tender_lot）。 */
    @TableId(value = "lot_id", type = IdType.INPUT)
    private Long lotId;
    /** 归档快照 JSON，包含标段全生命周期数据。 */
    private String snapshotJson;
    /** 归档快照 JSON 的 SHA-256 摘要，用于校验防篡改。 */
    private String snapshotSha256;
    /** 归档时刻审计哈希链的链头哈希。 */
    private String auditHeadHash;
    /** 执行归档操作的用户 ID。 */
    private Long createdBy;
    /** 归档时间（UTC）。 */
    private Instant createdAt;

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public void setSnapshotJson(String snapshotJson) {
        this.snapshotJson = snapshotJson;
    }

    public String getSnapshotSha256() {
        return snapshotSha256;
    }

    public void setSnapshotSha256(String snapshotSha256) {
        this.snapshotSha256 = snapshotSha256;
    }

    public String getAuditHeadHash() {
        return auditHeadHash;
    }

    public void setAuditHeadHash(String auditHeadHash) {
        this.auditHeadHash = auditHeadHash;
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
}
