package com.jiaoyi.objection;

import java.time.Instant;

/**
 * 异议/投诉案件领域对象，记录供应商提出的质疑及有权角色的处理决定。
 *
 * @param id 案件记录主键
 * @param lotId 关联标段 ID
 * @param supplierOrgId 提出异议或投诉的供应商组织 ID
 * @param createdBy 提交人用户 ID
 * @param caseType 案件类型：OBJECTION 为异议，COMPLAINT 为投诉
 * @param title 案件标题
 * @param content 案件正文说明
 * @param status 当前处理状态：OPEN、REJECTED 或 UPHELD
 * @param decisionNote 处理决定说明；尚未处理时为 null
 * @param decidedBy 作出处理的用户 ID；尚未处理时为 null
 * @param decidedAt 处理时间（UTC）；尚未处理时为 null
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
public record ObjectionCase(
        long id,
        long lotId,
        long supplierOrgId,
        long createdBy,
        ObjectionCaseType caseType,
        String title,
        String content,
        ObjectionCaseStatus status,
        String decisionNote,
        Long decidedBy,
        Instant decidedAt,
        Instant createdAt,
        Instant updatedAt) {
}
