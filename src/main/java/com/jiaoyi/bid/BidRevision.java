package com.jiaoyi.bid;

import java.time.Instant;

/**
 * 投标版本领域对象，保存一次密封提交的完整密文信封；旧版本永久保留。
 *
 * @param id 投标版本记录主键
 * @param bidId 所属投标记录 ID
 * @param lotId 所属标段 ID（冗余字段，便于按标段查询）
 * @param supplierOrgId 供应商组织 ID（冗余字段）
 * @param versionNo 该投标的版本号，从 1 起递增
 * @param idempotencyKey 客户端生成的幂等键，在同一供应商范围内唯一
 * @param requestFingerprint 请求内容指纹（SHA-256），用于校验同一幂等键的重放内容是否一致
 * @param wrappedKey 经 RSA-OAEP 包装的 AES-256 数据密钥
 * @param iv AES-256-GCM 使用的 12 字节初始化向量
 * @param keyId 加密所用密钥标识
 * @param ciphertext 投标正文密文，含 GCM 认证标签
 * @param ciphertextSha256 密文原始字节的 SHA-256 摘要，用于完整性校验与提交回执
 * @param submittedAt 提交时间（UTC）
 */
public record BidRevision(
        long id,
        long bidId,
        long lotId,
        long supplierOrgId,
        int versionNo,
        String idempotencyKey,
        String requestFingerprint,
        String wrappedKey,
        String iv,
        String keyId,
        String ciphertext,
        String ciphertextSha256,
        Instant submittedAt) {

    public SealedEnvelope envelope() {
        return new SealedEnvelope(keyId, wrappedKey, iv, ciphertext);
    }
}
