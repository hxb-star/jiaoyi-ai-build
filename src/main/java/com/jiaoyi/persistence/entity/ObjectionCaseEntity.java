package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 异议/投诉案件表（objection_case）实体。 */
@TableName("objection_case")
public class ObjectionCaseEntity {

    /** 案件记录主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 关联标段 ID。 */
    private Long lotId;
    /** 提出异议或投诉的供应商组织 ID。 */
    private Long supplierOrgId;
    /** 提交人用户 ID。 */
    private Long createdBy;
    /** 案件类型编码：OBJECTION（异议）或 COMPLAINT（投诉）。 */
    private String caseType;
    /** 案件标题。 */
    private String title;
    /** 案件正文。 */
    private String content;
    /** 案件状态编码：OPEN、REJECTED 或 UPHELD。 */
    private String status;
    /** 处理决定说明；尚未处理时为 null。 */
    private String decisionNote;
    /** 作出处理的用户 ID；尚未处理时为 null。 */
    private Long decidedBy;
    /** 处理时间（UTC）；尚未处理时为 null。 */
    private Instant decidedAt;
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

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public String getCaseType() {
        return caseType;
    }

    public void setCaseType(String caseType) {
        this.caseType = caseType;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public void setDecisionNote(String decisionNote) {
        this.decisionNote = decisionNote;
    }

    public Long getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(Long decidedBy) {
        this.decidedBy = decidedBy;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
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
