package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 附件元数据表（attachment）的持久化实体；文件内容只在 MinIO 中保存。
 */
@TableName("attachment")
public class AttachmentEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属标段 ID。 */
    private Long lotId;
    /** 附件种类：TENDER 或 BID。 */
    private String kind;
    /** 所属组织 ID：招标文件为采购人组织，投标文件为供应商组织。 */
    private Long ownerOrgId;
    /** 发起上传的用户 ID。 */
    private Long uploadedBy;
    /** 原始文件名。 */
    private String originalName;
    /** 原始 MIME 类型。 */
    private String contentType;
    /** 明文文件字节数。 */
    private Long sizeBytes;
    /** 明文文件 SHA-256。 */
    private String sha256;
    /** 当前对象键：暂存键或最终键。 */
    private String objectKey;
    /** 附件状态。 */
    private String status;
    /** 绑定的投标版本 ID；仅投标文件使用。 */
    private Long bidRevisionId;
    /** 开标后写入的 Base64 文件密钥。 */
    private String fileKey;
    /** 开标后写入的 Base64 GCM 初始化向量。 */
    private String fileIv;
    /** 创建时间（UTC）。 */
    private Instant createdAt;
    /** 上传完成确认时间（UTC）。 */
    private Instant completedAt;
    /** 开标校验成功时间（UTC）。 */
    private Instant openedAt;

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

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public Long getOwnerOrgId() {
        return ownerOrgId;
    }

    public void setOwnerOrgId(Long ownerOrgId) {
        this.ownerOrgId = ownerOrgId;
    }

    public Long getUploadedBy() {
        return uploadedBy;
    }

    public void setUploadedBy(Long uploadedBy) {
        this.uploadedBy = uploadedBy;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public String getObjectKey() {
        return objectKey;
    }

    public void setObjectKey(String objectKey) {
        this.objectKey = objectKey;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getBidRevisionId() {
        return bidRevisionId;
    }

    public void setBidRevisionId(Long bidRevisionId) {
        this.bidRevisionId = bidRevisionId;
    }

    public String getFileKey() {
        return fileKey;
    }

    public void setFileKey(String fileKey) {
        this.fileKey = fileKey;
    }

    public String getFileIv() {
        return fileIv;
    }

    public void setFileIv(String fileIv) {
        this.fileIv = fileIv;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(Instant openedAt) {
        this.openedAt = openedAt;
    }
}
