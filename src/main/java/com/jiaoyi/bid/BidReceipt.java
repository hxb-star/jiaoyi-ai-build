package com.jiaoyi.bid;

import java.time.Instant;

/**
 * 密封投标提交回执，用于向供应商确认本次提交的版本及密文完整性。
 *
 * @param bidId 投标记录 ID
 * @param lotId 所属标段 ID
 * @param versionNo 本次提交生成的投标版本号
 * @param ciphertextSha256 密文原始字节的 SHA-256 摘要
 * @param submittedAt 服务器接收提交的时间（UTC）
 */
public record BidReceipt(
        long bidId,
        long lotId,
        int versionNo,
        String ciphertextSha256,
        Instant submittedAt) {
}
