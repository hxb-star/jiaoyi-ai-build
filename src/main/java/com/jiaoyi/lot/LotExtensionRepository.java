package com.jiaoyi.lot;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.LotExtensionEntity;
import com.jiaoyi.persistence.mapper.LotExtensionMapper;

/** 标段扩展配置的数据访问；旧标段没有扩展行时按担保金额 0 与无专家面板处理。 */
@Repository
public class LotExtensionRepository {

    private final LotExtensionMapper extensions;

    public LotExtensionRepository(LotExtensionMapper extensions) {
        this.extensions = extensions;
    }

    public Optional<LotExtension> findByLot(long lotId) {
        return Optional.ofNullable(extensions.selectById(lotId)).map(LotExtensionRepository::toDomain);
    }

    public long bidBondCents(long lotId) {
        return findByLot(lotId).map(LotExtension::bidBondCents).orElse(0L);
    }

    /** 草稿保存时写入/更新担保金额；保持已配置的专家面板不变。 */
    public void saveDraftBondCents(long lotId, long bidBondCents, Instant now) {
        LotExtensionEntity existing = extensions.selectById(lotId);
        if (existing == null) {
            LotExtensionEntity entity = new LotExtensionEntity();
            entity.setLotId(lotId);
            entity.setBidBondCents(bidBondCents);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            extensions.insert(entity);
            return;
        }
        extensions.update(null, new LambdaUpdateWrapper<LotExtensionEntity>()
                .eq(LotExtensionEntity::getLotId, lotId)
                .set(LotExtensionEntity::getBidBondCents, bidBondCents)
                .set(LotExtensionEntity::getUpdatedAt, now));
    }

    /** 更新专家面板；调用方必须已持有标段行锁并校验草稿状态与用户角色。 */
    public void saveExpertPanel(long lotId, long reviewerUserId, List<Long> scorerUserIds, Instant now) {
        String scorerIds = scorerUserIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        int updated = extensions.update(null, new LambdaUpdateWrapper<LotExtensionEntity>()
                .eq(LotExtensionEntity::getLotId, lotId)
                .set(LotExtensionEntity::getExpertReviewerUserId, reviewerUserId)
                .set(LotExtensionEntity::getExpertScorerIds, scorerIds)
                .set(LotExtensionEntity::getUpdatedAt, now));
        if (updated == 1) {
            return;
        }
        // 极少数旧数据没有扩展行时补建；担保金额默认为 0。
        LotExtensionEntity entity = new LotExtensionEntity();
        entity.setLotId(lotId);
        entity.setBidBondCents(0L);
        entity.setExpertReviewerUserId(reviewerUserId);
        entity.setExpertScorerIds(scorerIds);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        extensions.insert(entity);
    }

    private static LotExtension toDomain(LotExtensionEntity entity) {
        List<Long> scorers = entity.getExpertScorerIds() == null || entity.getExpertScorerIds().isBlank()
                ? List.of()
                : Arrays.stream(entity.getExpertScorerIds().split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(Long::valueOf)
                        .toList();
        return new LotExtension(
                entity.getLotId(),
                entity.getBidBondCents() == null ? 0L : entity.getBidBondCents(),
                entity.getExpertReviewerUserId(),
                scorers,
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
