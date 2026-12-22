package com.jiaoyi.archive;

import java.time.Instant;

/**
 * 标段归档领域对象，保存归档时的全流程快照及防篡改校验值。
 *
 * @param lotId 标段 ID，与标段主键一一对应
 * @param snapshotJson 标段全生命周期快照 JSON
 * @param snapshotSha256 归档快照 JSON 的 SHA-256 摘要，用于防篡改校验
 * @param auditHeadHash 归档时刻审计哈希链的链头哈希
 * @param createdBy 执行归档操作的用户 ID
 * @param createdAt 归档时间（UTC）
 */
public record ArchiveRecord(
        long lotId,
        String snapshotJson,
        String snapshotSha256,
        String auditHeadHash,
        long createdBy,
        Instant createdAt) {
}
