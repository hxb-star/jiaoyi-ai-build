package com.jiaoyi.objection;

import java.time.Instant;

/** 异议/投诉案件领域对象。 */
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
