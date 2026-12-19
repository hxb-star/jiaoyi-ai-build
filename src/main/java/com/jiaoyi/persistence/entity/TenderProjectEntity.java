package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 招标项目表（tender_project）实体。
 * 保存项目顶层信息，一个项目可包含一个或多个标段（当前阶段仅一个）。
 */
@TableName("tender_project")
public class TenderProjectEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 项目编号（唯一）。 */
    private String projectNo;
    /** 所属行政区划代码。 */
    private String regionCode;
    /** 项目名称。 */
    private String name;
    /** 项目描述。 */
    private String description;
    /** 采购人组织 ID。 */
    private Long purchaserOrgId;
    /** 创建人用户 ID。 */
    private Long createdBy;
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

    public String getProjectNo() {
        return projectNo;
    }

    public void setProjectNo(String projectNo) {
        this.projectNo = projectNo;
    }

    public String getRegionCode() {
        return regionCode;
    }

    public void setRegionCode(String regionCode) {
        this.regionCode = regionCode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getPurchaserOrgId() {
        return purchaserOrgId;
    }

    public void setPurchaserOrgId(Long purchaserOrgId) {
        this.purchaserOrgId = purchaserOrgId;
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
}
