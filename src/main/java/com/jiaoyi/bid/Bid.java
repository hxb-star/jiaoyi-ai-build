package com.jiaoyi.bid;

import java.time.Instant;

/**
 * 投标领域对象，表示某供应商在标段下的当前投标摘要；投标正文密文保存在版本记录中。
 *
 * @param id 投标记录主键
 * @param lotId 所属标段 ID
 * @param supplierOrgId 投标供应商组织 ID
 * @param status 当前投标状态
 * @param currentVersion 当前最新投标版本号，0 表示尚未提交过版本
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 */
public record Bid(
        long id,
        long lotId,
        long supplierOrgId,
        BidStatus status,
        int currentVersion,
        Instant createdAt,
        Instant updatedAt) {
}
