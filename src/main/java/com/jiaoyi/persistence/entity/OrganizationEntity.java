package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 组织表（organization）实体。
 * 包含采购人、供应商、监管单位等参与主体。
 */
@TableName("organization")
public class OrganizationEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属行政区划代码。 */
    private String regionCode;
    /** 组织名称。 */
    private String name;
    /** 组织类型：PURCHASER（采购人）、SUPPLIER（供应商）、REGULATOR（监管单位）。 */
    private String orgType;
    /** 统一社会信用代码（唯一）。 */
    private String creditCode;
    /** 是否启用。 */
    private Boolean enabled;
    /** 创建时间（UTC）。 */
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public String getOrgType() {
        return orgType;
    }

    public void setOrgType(String orgType) {
        this.orgType = orgType;
    }

    public String getCreditCode() {
        return creditCode;
    }

    public void setCreditCode(String creditCode) {
        this.creditCode = creditCode;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
