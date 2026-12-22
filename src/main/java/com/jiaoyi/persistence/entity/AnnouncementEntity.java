package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 公告表（announcement）实体，每标段每种类型只生成一条时点快照。 */
@TableName("announcement")
public class AnnouncementEntity {

    /** 公告记录主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属标段 ID。 */
    private Long lotId;
    /** 公告类型编码，同一标段每种类型只生成一条快照。 */
    private String announcementType;
    /** 公告标题。 */
    private String title;
    /** 公告正文快照。 */
    private String content;
    /** 发布时间（UTC）。 */
    private Instant publishedAt;
    /** 公示期截止时间（UTC）；无公示期的公告为 null。 */
    private Instant periodEndAt;
    /** 记录创建时间（UTC）。 */
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public String getAnnouncementType() {
        return announcementType;
    }

    public void setAnnouncementType(String announcementType) {
        this.announcementType = announcementType;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getPeriodEndAt() {
        return periodEndAt;
    }

    public void setPeriodEndAt(Instant periodEndAt) {
        this.periodEndAt = periodEndAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
