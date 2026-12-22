package com.jiaoyi.audit;

import java.time.Instant;

/**
 * 审计日志领域对象，记录一次关键业务操作及其哈希链校验信息。
 *
 * @param id 审计日志记录主键
 * @param seq 审计序号，全局单调递增并决定哈希链顺序
 * @param occurredAt 业务事件发生时间（UTC）
 * @param actorId 操作人用户 ID；系统或匿名操作时可为空
 * @param actorUsername 操作人用户名快照
 * @param action 操作动作编码，如 BID_SEALED、BID_WITHDRAWN
 * @param entityType 关联实体类型，如 LOT、BID、PROJECT
 * @param entityId 关联实体主键 ID
 * @param detailsJson 操作明细 JSON
 * @param prevHash 前一条审计记录的哈希，构成哈希链
 * @param entryHash 本条审计记录的哈希，用于链式完整性校验
 */
public record AuditEntry(
        long id,
        long seq,
        Instant occurredAt,
        Long actorId,
        String actorUsername,
        String action,
        String entityType,
        long entityId,
        String detailsJson,
        String prevHash,
        String entryHash) {
}
