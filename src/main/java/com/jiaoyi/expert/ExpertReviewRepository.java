package com.jiaoyi.expert;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.ExpertReviewEntity;
import com.jiaoyi.persistence.mapper.ExpertReviewMapper;

/** 专家评审轮次数据访问，所有状态迁移都带期望当前状态条件。 */
@Repository
public class ExpertReviewRepository {

    private final ExpertReviewMapper reviews;

    public ExpertReviewRepository(ExpertReviewMapper reviews) {
        this.reviews = reviews;
    }

    public long insert(long lotId, int roundNo, ExpertReviewStatus status, Instant now) {
        ExpertReviewEntity entity = new ExpertReviewEntity();
        entity.setLotId(lotId);
        entity.setRoundNo(roundNo);
        entity.setStatus(status.name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        reviews.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建专家评审轮次后未取得主键");
        }
        return entity.getId();
    }

    public Optional<ExpertReview> findActive(long lotId) {
        return Optional.ofNullable(reviews.selectActiveByLot(lotId)).map(ExpertReviewRepository::toDomain);
    }

    public Optional<ExpertReview> findLatest(long lotId) {
        ExpertReviewEntity entity = reviews.selectOne(new LambdaQueryWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getLotId, lotId)
                .orderByDesc(ExpertReviewEntity::getRoundNo)
                .last("LIMIT 1"));
        return Optional.ofNullable(entity).map(ExpertReviewRepository::toDomain);
    }

    public Optional<ExpertReview> findByLotAndRound(long lotId, int roundNo) {
        ExpertReviewEntity entity = reviews.selectOne(new LambdaQueryWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getLotId, lotId)
                .eq(ExpertReviewEntity::getRoundNo, roundNo));
        return Optional.ofNullable(entity).map(ExpertReviewRepository::toDomain);
    }

    public List<ExpertReview> findByLot(long lotId) {
        return reviews.selectList(new LambdaQueryWrapper<ExpertReviewEntity>()
                        .eq(ExpertReviewEntity::getLotId, lotId)
                        .orderByAsc(ExpertReviewEntity::getRoundNo))
                .stream().map(ExpertReviewRepository::toDomain).toList();
    }

    public long countByStatus(ExpertReviewStatus status) {
        Long count = reviews.selectCount(new LambdaQueryWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getStatus, status.name()));
        return count == null ? 0L : count;
    }

    public int markReady(long id, Instant now) {
        return reviews.update(null, new LambdaUpdateWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getId, id)
                .eq(ExpertReviewEntity::getStatus, ExpertReviewStatus.PENDING.name())
                .set(ExpertReviewEntity::getStatus, ExpertReviewStatus.READY.name())
                .set(ExpertReviewEntity::getUpdatedAt, now));
    }

    public int markReturned(long id, long reviewerId, String reason, Instant now) {
        return reviews.update(null, new LambdaUpdateWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getId, id)
                .eq(ExpertReviewEntity::getStatus, ExpertReviewStatus.READY.name())
                .set(ExpertReviewEntity::getStatus, ExpertReviewStatus.RETURNED.name())
                .set(ExpertReviewEntity::getReturnReason, reason)
                .set(ExpertReviewEntity::getReviewedBy, reviewerId)
                .set(ExpertReviewEntity::getReviewedAt, now)
                .set(ExpertReviewEntity::getUpdatedAt, now));
    }

    public int markConfirmed(long id, long reviewerId, Instant now) {
        return reviews.update(null, new LambdaUpdateWrapper<ExpertReviewEntity>()
                .eq(ExpertReviewEntity::getId, id)
                .eq(ExpertReviewEntity::getStatus, ExpertReviewStatus.READY.name())
                .set(ExpertReviewEntity::getStatus, ExpertReviewStatus.CONFIRMED.name())
                .set(ExpertReviewEntity::getReviewedBy, reviewerId)
                .set(ExpertReviewEntity::getReviewedAt, now)
                .set(ExpertReviewEntity::getUpdatedAt, now));
    }

    private static ExpertReview toDomain(ExpertReviewEntity entity) {
        return new ExpertReview(
                entity.getId(),
                entity.getLotId(),
                entity.getRoundNo(),
                ExpertReviewStatus.valueOf(entity.getStatus()),
                entity.getReturnReason(),
                entity.getReviewedBy(),
                entity.getReviewedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
