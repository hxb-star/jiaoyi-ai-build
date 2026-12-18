package com.jiaoyi.project;

import java.time.Instant;

public record TenderProject(
        long id,
        String projectNo,
        String regionCode,
        String name,
        String description,
        long purchaserOrgId,
        long createdBy,
        Instant createdAt,
        Instant updatedAt) {
}
