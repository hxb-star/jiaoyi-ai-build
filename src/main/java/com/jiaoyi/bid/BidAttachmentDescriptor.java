package com.jiaoyi.bid;

/**
 * 密封投标载荷中携带的投标附件描述。
 *
 * @param id 已绑定到该投标版本的投标附件 ID，必须为正数
 * @param key Base64 编码的 32 字节 AES-256 文件密钥
 * @param iv Base64 编码的 12 字节 AES-GCM 初始化向量
 */
public record BidAttachmentDescriptor(long id, String key, String iv) {
}
