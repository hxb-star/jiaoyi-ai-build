package com.jiaoyi.expert;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.persistence.entity.ExpertScoreEntity;
import com.jiaoyi.persistence.mapper.ExpertScoreMapper;

/** 专家评分数据访问；评分只追加，不提供修改或删除方法。 */
@Repository
public class ExpertScoreRepository {

    private final ExpertScoreMapper scores;

    public ExpertScoreRepository(ExpertScoreMapper scores) {
        this.scores = scores;
    }

    public void insert(long lotId, int roundNo, long expertUserId, long bidId, int score, Instant now) {
        ExpertScoreEntity entity = new ExpertScoreEntity();
        entity.setLotId(lotId);
        entity.setRoundNo(roundNo);
        entity.setExpertUserId(expertUserId);
        entity.setBidId(bidId);
        entity.setScore(score);
        entity.setSubmittedAt(now);
        scores.insert(entity);
    }

    public List<ExpertScore> findByRound(long lotId, int roundNo) {
        return scores.selectList(new LambdaQueryWrapper<ExpertScoreEntity>()
                        .eq(ExpertScoreEntity::getLotId, lotId)
                        .eq(ExpertScoreEntity::getRoundNo, roundNo)
                        .orderByAsc(ExpertScoreEntity::getExpertUserId)
                        .orderByAsc(ExpertScoreEntity::getBidId))
                .stream().map(ExpertScoreRepository::toDomain).toList();
    }

    public List<ExpertScore> findByRoundAndExpert(long lotId, int roundNo, long expertUserId) {
        return scores.selectList(new LambdaQueryWrapper<ExpertScoreEntity>()
                        .eq(ExpertScoreEntity::getLotId, lotId)
                        .eq(ExpertScoreEntity::getRoundNo, roundNo)
                        .eq(ExpertScoreEntity::getExpertUserId, expertUserId)
                        .orderByAsc(ExpertScoreEntity::getBidId))
                .stream().map(ExpertScoreRepository::toDomain).toList();
    }

    public boolean hasSubmitted(long lotId, int roundNo, long expertUserId) {
        Long count = scores.selectCount(new LambdaQueryWrapper<ExpertScoreEntity>()
                .eq(ExpertScoreEntity::getLotId, lotId)
                .eq(ExpertScoreEntity::getRoundNo, roundNo)
                .eq(ExpertScoreEntity::getExpertUserId, expertUserId));
        return count != null && count > 0;
    }

    public int countDistinctExperts(long lotId, int roundNo) {
        return scores.countDistinctExperts(lotId, roundNo);
    }

    public List<ExpertScore> findByLot(long lotId) {
        return scores.selectList(new LambdaQueryWrapper<ExpertScoreEntity>()
                        .eq(ExpertScoreEntity::getLotId, lotId)
                        .orderByAsc(ExpertScoreEntity::getRoundNo)
                        .orderByAsc(ExpertScoreEntity::getExpertUserId)
                        .orderByAsc(ExpertScoreEntity::getBidId))
                .stream().map(ExpertScoreRepository::toDomain).toList();
    }

    private static ExpertScore toDomain(ExpertScoreEntity entity) {
        return new ExpertScore(
                entity.getId(),
                entity.getLotId(),
                entity.getRoundNo(),
                entity.getExpertUserId(),
                entity.getBidId(),
                entity.getScore(),
                entity.getSubmittedAt());
    }
}
