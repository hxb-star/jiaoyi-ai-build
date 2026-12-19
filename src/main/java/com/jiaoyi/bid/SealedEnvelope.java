package com.jiaoyi.bid;

/**
 * 开标前服务端持有的密封投标：仅包含密文和经 RSA 包装的 AES 数据密钥。
 * Base64 字符串使用标准字母表。
 */
public record SealedEnvelope(
        String keyId,
        String wrappedKey,
        String iv,
        String ciphertext) {
}
