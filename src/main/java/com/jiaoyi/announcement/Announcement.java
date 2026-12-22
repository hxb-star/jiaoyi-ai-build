package com.jiaoyi.announcement;

import java.time.Instant;

/**
 * 公告领域对象；只包含可公开的标题、正文快照与时间。
 *
 * @param id 公告记录主键
 * @param lotId 所属标段 ID
 * @param announcementType 公告类型编码，同一标段每种类型只生成一条快照
 * @param title 公告标题
 * @param content 公告正文快照
 * @param publishedAt 发布时间（UTC）
 * @param periodEndAt 公示期截止时间（UTC）；中标结果公告等无公示期时为 null
 * @param createdAt 记录创建时间（UTC）
 */
public record Announcement(
        long id,
        long lotId,
        String announcementType,
        String title,
        String content,
        Instant publishedAt,
        Instant periodEndAt,
        Instant createdAt) {
}
