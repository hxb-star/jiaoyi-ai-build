package com.jiaoyi.announcement;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.persistence.entity.AnnouncementEntity;
import com.jiaoyi.persistence.mapper.AnnouncementMapper;

/** 公告数据访问。 */
@Repository
public class AnnouncementRepository {

    private final AnnouncementMapper announcements;

    public AnnouncementRepository(AnnouncementMapper announcements) {
        this.announcements = announcements;
    }

    public long insert(long lotId, String type, String title, String content,
                       Instant publishedAt, Instant periodEndAt, Instant now) {
        AnnouncementEntity entity = new AnnouncementEntity();
        entity.setLotId(lotId);
        entity.setAnnouncementType(type);
        entity.setTitle(title);
        entity.setContent(content);
        entity.setPublishedAt(publishedAt);
        entity.setPeriodEndAt(periodEndAt);
        entity.setCreatedAt(now);
        announcements.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建公告后未取得主键");
        }
        return entity.getId();
    }

    public Optional<Announcement> findById(long id) {
        return Optional.ofNullable(announcements.selectById(id)).map(AnnouncementRepository::toDomain);
    }

    public List<Announcement> findByLot(long lotId) {
        return announcements.selectList(new LambdaQueryWrapper<AnnouncementEntity>()
                        .eq(AnnouncementEntity::getLotId, lotId)
                        .orderByAsc(AnnouncementEntity::getId))
                .stream().map(AnnouncementRepository::toDomain).toList();
    }

    public List<Announcement> findAllPublic() {
        return announcements.selectList(new LambdaQueryWrapper<AnnouncementEntity>()
                        .orderByDesc(AnnouncementEntity::getPublishedAt)
                        .orderByDesc(AnnouncementEntity::getId))
                .stream().map(AnnouncementRepository::toDomain).toList();
    }

    private static Announcement toDomain(AnnouncementEntity entity) {
        return new Announcement(
                entity.getId(),
                entity.getLotId(),
                entity.getAnnouncementType(),
                entity.getTitle(),
                entity.getContent(),
                entity.getPublishedAt(),
                entity.getPeriodEndAt(),
                entity.getCreatedAt());
    }
}
