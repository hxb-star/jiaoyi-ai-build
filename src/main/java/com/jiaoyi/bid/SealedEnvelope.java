package com.jiaoyi.bid;

/**
 * 开标前服务端持有的密封投标：仅包含密文和经 RSA 包装的 AES 数据密钥。
 * Base64 字符串使用标准字母表。
 *
 * @param keyId 加密所用密钥标识
 * @param wrappedKey 经 RSA-OAEP 包装的 AES-256 数据密钥
 * @param iv AES-256-GCM 使用的 12 字节初始化向量
 * @param ciphertext AES-256-GCM 密文，含 16 字节认证标签
 */
public record SealedEnvelope(
        String keyId,
        String wrappedKey,
        String iv,
        String ciphertext) {
}
