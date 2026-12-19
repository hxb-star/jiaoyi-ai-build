package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 投标主表（bid）实体。
 * 每个（标段，供应商）组合唯一一条，记录该供应商的当前投标状态与最新版本号；
 * 投标正文密文保存在 bid_revision 表。
 */
@TableName("bid")
public class BidEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 标段 ID。 */
    private Long lotId;
    /** 投标供应商组织 ID。 */
    private Long supplierOrgId;
    /** 投标状态，取值见 {@link com.jiaoyi.bid.BidStatus}：PENDING/SEALED/WITHDRAWN/OPENED/VALID/INVALID。 */
    private String status;
    /** 当前最新投标版本号，0 表示尚未提交过版本。 */
    private Integer currentVersion;
    /** 创建时间（UTC）。 */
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

    public Long getSupplierOrgId() {
        return supplierOrgId;
    }

    public void setSupplierOrgId(Long supplierOrgId) {
        this.supplierOrgId = supplierOrgId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getCurrentVersion() {
        return currentVersion;
    }

    public void setCurrentVersion(Integer currentVersion) {
        this.currentVersion = currentVersion;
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
