package com.jiaoyi.announcement;

import java.time.Instant;

/** 公告领域对象；只包含可公开的标题、正文快照与时间。 */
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
