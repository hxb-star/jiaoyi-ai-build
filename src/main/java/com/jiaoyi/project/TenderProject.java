package com.jiaoyi.project;

import java.time.Instant;

/**
 * 采购项目领域对象，是标段的上级业务实体。
 *
 * @param id 项目主键
 * @param projectNo 项目编号（唯一）
 * @param regionCode 所属行政区划代码
 * @param name 项目名称
 * @param description 项目概况
 * @param purchaserOrgId 采购人组织 ID
 * @param createdBy 创建人用户 ID
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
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
