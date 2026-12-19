package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 投标版本表（bid_revision）实体。
 * 保存每次密封提交的完整密文信封，旧版本永久保留；投标正文只以密文形式存在。
 */
@TableName("bid_revision")
public class BidRevisionEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属投标记录 ID。 */
    private Long bidId;
    /** 标段 ID（冗余字段，便于按标段查询）。 */
    private Long lotId;
    /** 供应商组织 ID（冗余字段）。 */
    private Long supplierOrgId;
    /** 该投标的版本号，从 1 起递增，与 bidId 组合唯一。 */
    private Integer versionNo;
    /** 客户端生成的幂等键，与 supplierOrgId 组合唯一。 */
    private String idempotencyKey;
    /** 请求指纹（SHA-256），用于校验同一幂等键的重放请求内容是否一致。 */
    private String requestFingerprint;
    /** 被密封密钥包裹的对称密钥（信封加密）。 */
    private String wrappedKey;
    /** 对称加密使用的初始化向量（IV）。 */
    private String iv;
    /** 加密所用密钥标识。 */
    private String keyId;
    /** 投标正文密文。 */
    private String ciphertext;
    /** 密文 SHA-256 摘要，用于完整性校验与提交回执。 */
    private String ciphertextSha256;
    /** 提交时间（UTC）。 */
    private Instant submittedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getBidId() {
        return bidId;
    }

    public void setBidId(Long bidId) {
        this.bidId = bidId;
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

    public Integer getVersionNo() {
        return versionNo;
    }

    public void setVersionNo(Integer versionNo) {
        this.versionNo = versionNo;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public void setRequestFingerprint(String requestFingerprint) {
        this.requestFingerprint = requestFingerprint;
    }

    public String getWrappedKey() {
        return wrappedKey;
    }

    public void setWrappedKey(String wrappedKey) {
        this.wrappedKey = wrappedKey;
    }

    public String getIv() {
        return iv;
    }

    public void setIv(String iv) {
        this.iv = iv;
    }

    public String getKeyId() {
        return keyId;
    }

    public void setKeyId(String keyId) {
        this.keyId = keyId;
    }

    public String getCiphertext() {
        return ciphertext;
    }

    public void setCiphertext(String ciphertext) {
        this.ciphertext = ciphertext;
    }

    public String getCiphertextSha256() {
        return ciphertextSha256;
    }

    public void setCiphertextSha256(String ciphertextSha256) {
        this.ciphertextSha256 = ciphertextSha256;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }
}
