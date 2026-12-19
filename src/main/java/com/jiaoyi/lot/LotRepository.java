package com.jiaoyi.lot;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.TenderLotEntity;
import com.jiaoyi.persistence.mapper.TenderLotMapper;

@Repository
public class LotRepository {

    private final TenderLotMapper lots;

    public LotRepository(TenderLotMapper lots) {
        this.lots = lots;
    }

    public long insert(long projectId, String lotNo, String name, long maxPriceCents,
                       Instant bidDeadline, long publicitySeconds, String evaluationRule, Instant now) {
        TenderLotEntity entity = new TenderLotEntity();
        entity.setProjectId(projectId);
        entity.setLotNo(lotNo);
        entity.setName(name);
        entity.setMaxPriceCents(maxPriceCents);
        entity.setBidDeadline(bidDeadline);
        entity.setPublicitySeconds(publicitySeconds);
        entity.setEvaluationRule(evaluationRule);
        entity.setStatus(LotStatus.DRAFT.name());
        entity.setVersion(0L);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        lots.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建标段后未取得主键");
        }
        return entity.getId();
    }

    public Optional<TenderLot> findById(long id) {
        return Optional.ofNullable(lots.selectById(id)).map(LotRepository::toDomain);
    }

    /** 开标、评审、评审规则决策等互斥动作使用排他锁。 */
    public Optional<TenderLot> findByIdForUpdate(long id) {
        return Optional.ofNullable(lots.selectByIdForUpdate(id)).map(LotRepository::toDomain);
    }

    /**
     * 投标/撤回路径使用共享锁：多个供应商可以并发提交，但开标获得排他锁时会等待所有已进入的
     * 投标事务提交；开标提交后新来的投标会看到已关闭状态。MySQL 5.7 与 8.0 均支持该语法。
     */
    public Optional<TenderLot> findByIdForShare(long id) {
        return Optional.ofNullable(lots.selectByIdForShare(id)).map(LotRepository::toDomain);
    }

    public List<TenderLot> findAll() {
        return lots.selectList(new LambdaQueryWrapper<TenderLotEntity>()
                        .orderByDesc(TenderLotEntity::getId))
                .stream().map(LotRepository::toDomain).toList();
    }

    public List<Long> findIdsByStatus(LotStatus status) {
        return lots.selectList(new LambdaQueryWrapper<TenderLotEntity>()
                        .select(TenderLotEntity::getId)
                        .eq(TenderLotEntity::getStatus, status.name())
                        .orderByAsc(TenderLotEntity::getId))
                .stream().map(TenderLotEntity::getId).toList();
    }

    public List<Long> findIdsByStatusAndDeadlineAtOrBefore(LotStatus status, Instant deadline) {
        return lots.selectList(new LambdaQueryWrapper<TenderLotEntity>()
                        .select(TenderLotEntity::getId)
                        .eq(TenderLotEntity::getStatus, status.name())
                        .le(TenderLotEntity::getBidDeadline, deadline)
                        .orderByAsc(TenderLotEntity::getId))
                .stream().map(TenderLotEntity::getId).toList();
    }

    public int updateDraft(long id, String name, long maxPriceCents, Instant deadline,
                           long publicitySeconds, String evaluationRule, Instant now) {
        return lots.update(null, statusUpdate(id, LotStatus.DRAFT)
                .set(TenderLotEntity::getName, name)
                .set(TenderLotEntity::getMaxPriceCents, maxPriceCents)
                .set(TenderLotEntity::getBidDeadline, deadline)
                .set(TenderLotEntity::getPublicitySeconds, publicitySeconds)
                .set(TenderLotEntity::getEvaluationRule, evaluationRule)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int markPublished(long id, Instant now) {
        return lots.update(null, statusUpdate(id, LotStatus.DRAFT)
                .set(TenderLotEntity::getStatus, LotStatus.PUBLISHED.name())
                .set(TenderLotEntity::getPublishedAt, now)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int markOpened(long id, Instant now) {
        return lots.update(null, statusUpdate(id, LotStatus.PUBLISHED)
                .set(TenderLotEntity::getStatus, LotStatus.OPENED.name())
                .set(TenderLotEntity::getOpenedAt, now)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int markEvaluated(long id, Instant now, long candidateBidId, long candidateSupplierOrgId,
                             long candidatePriceCents) {
        return lots.update(null, statusUpdate(id, LotStatus.OPENED)
                .set(TenderLotEntity::getStatus, LotStatus.EVALUATED.name())
                .set(TenderLotEntity::getEvaluatedAt, now)
                .set(TenderLotEntity::getCandidateBidId, candidateBidId)
                .set(TenderLotEntity::getCandidateSupplierOrgId, candidateSupplierOrgId)
                .set(TenderLotEntity::getCandidatePriceCents, candidatePriceCents)
                .set(TenderLotEntity::getFailureReason, null)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int markFailed(long id, Instant now, String reason) {
        return lots.update(null, statusUpdate(id, LotStatus.OPENED)
                .set(TenderLotEntity::getStatus, LotStatus.FAILED.name())
                .set(TenderLotEntity::getEvaluatedAt, now)
                .set(TenderLotEntity::getFailureReason, reason)
                .set(TenderLotEntity::getCandidateBidId, null)
                .set(TenderLotEntity::getCandidateSupplierOrgId, null)
                .set(TenderLotEntity::getCandidatePriceCents, null)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    /** 开标后进入专家评审：只允许从 OPENED 条件迁移。 */
    public int markExpertReview(long id, Instant now) {
        return lots.update(null, statusUpdate(id, LotStatus.OPENED)
                .set(TenderLotEntity::getStatus, LotStatus.EXPERT_REVIEW.name())
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    /** 专家复核确认后写入评审结果与中标候选人：只允许从 EXPERT_REVIEW 条件迁移。 */
    public int markEvaluatedFromExpert(long id, Instant now, long candidateBidId,
                                       long candidateSupplierOrgId, long candidatePriceCents) {
        return lots.update(null, statusUpdate(id, LotStatus.EXPERT_REVIEW)
                .set(TenderLotEntity::getStatus, LotStatus.EVALUATED.name())
                .set(TenderLotEntity::getEvaluatedAt, now)
                .set(TenderLotEntity::getCandidateBidId, candidateBidId)
                .set(TenderLotEntity::getCandidateSupplierOrgId, candidateSupplierOrgId)
                .set(TenderLotEntity::getCandidatePriceCents, candidatePriceCents)
                .set(TenderLotEntity::getFailureReason, null)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    /** 专家评审阶段无有效投标时流标：只允许从 EXPERT_REVIEW 条件迁移。 */
    public int markFailedFromExpert(long id, Instant now, String reason) {
        return lots.update(null, statusUpdate(id, LotStatus.EXPERT_REVIEW)
                .set(TenderLotEntity::getStatus, LotStatus.FAILED.name())
                .set(TenderLotEntity::getEvaluatedAt, now)
                .set(TenderLotEntity::getFailureReason, reason)
                .set(TenderLotEntity::getCandidateBidId, null)
                .set(TenderLotEntity::getCandidateSupplierOrgId, null)
                .set(TenderLotEntity::getCandidatePriceCents, null)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    /** 公示期出现成立的异议/投诉后终止采购：只允许 PUBLICITY→FAILED。 */
    public int markTerminatedFromPublicity(long id, Instant now, String reason) {
        return lots.update(null, statusUpdate(id, LotStatus.PUBLICITY)
                .set(TenderLotEntity::getStatus, LotStatus.FAILED.name())
                .set(TenderLotEntity::getFailureReason, reason)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int startPublicity(long id, Instant now, Instant publicityEndAt) {
        return lots.update(null, statusUpdate(id, LotStatus.EVALUATED)
                .isNotNull(TenderLotEntity::getCandidateBidId)
                .set(TenderLotEntity::getStatus, LotStatus.PUBLICITY.name())
                .set(TenderLotEntity::getPublicityEndAt, publicityEndAt)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    public int markAwarded(long id, Instant now) {
        return lots.update(null, statusUpdate(id, LotStatus.PUBLICITY)
                .isNotNull(TenderLotEntity::getCandidateBidId)
                .set(TenderLotEntity::getStatus, LotStatus.AWARDED.name())
                .set(TenderLotEntity::getAwardedAt, now)
                .set(TenderLotEntity::getUpdatedAt, now)
                .setSql("awarded_bid_id = candidate_bid_id, "
                        + "awarded_supplier_org_id = candidate_supplier_org_id, "
                        + "award_price_cents = candidate_price_cents"));
    }

    public int markArchived(long id, LotStatus expectedStatus, Instant now) {
        return lots.update(null, statusUpdate(id, expectedStatus)
                .set(TenderLotEntity::getStatus, LotStatus.ARCHIVED.name())
                .set(TenderLotEntity::getArchivedAt, now)
                .set(TenderLotEntity::getUpdatedAt, now));
    }

    /** 状态迁移统一带“当前状态必须匹配”的条件，并同步递增版本号。 */
    private static LambdaUpdateWrapper<TenderLotEntity> statusUpdate(long id, LotStatus expectedStatus) {
        return new LambdaUpdateWrapper<TenderLotEntity>()
                .eq(TenderLotEntity::getId, id)
                .eq(TenderLotEntity::getStatus, expectedStatus.name())
                .setSql("version = version + 1");
    }

    private static TenderLot toDomain(TenderLotEntity entity) {
        return new TenderLot(
                entity.getId(),
                entity.getProjectId(),
                entity.getLotNo(),
                entity.getName(),
                entity.getMaxPriceCents(),
                entity.getBidDeadline(),
                entity.getPublicitySeconds(),
                entity.getEvaluationRule(),
                LotStatus.valueOf(entity.getStatus()),
                entity.getPublishedAt(),
                entity.getOpenedAt(),
                entity.getEvaluatedAt(),
                entity.getPublicityEndAt(),
                entity.getAwardedAt(),
                entity.getArchivedAt(),
                entity.getCandidateBidId(),
                entity.getCandidateSupplierOrgId(),
                entity.getCandidatePriceCents(),
                entity.getAwardedBidId(),
                entity.getAwardedSupplierOrgId(),
                entity.getAwardPriceCents(),
                entity.getFailureReason(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
