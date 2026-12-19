package com.jiaoyi.evaluation;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.jiaoyi.persistence.entity.EvaluationResultEntity;
import com.jiaoyi.persistence.mapper.EvaluationResultMapper;

@Repository
public class EvaluationRepository {

    private final EvaluationResultMapper evaluations;

    public EvaluationRepository(EvaluationResultMapper evaluations) {
        this.evaluations = evaluations;
    }

    public void insert(long lotId, long bidId, long supplierOrgId, String outcome, Long priceCents,
                       String reason, Integer rankNo, Instant evaluatedAt) {
        EvaluationResultEntity entity = new EvaluationResultEntity();
        entity.setLotId(lotId);
        entity.setBidId(bidId);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setOutcome(outcome);
        entity.setPriceCents(priceCents);
        entity.setReason(reason);
        entity.setRankNo(rankNo);
        entity.setEvaluatedAt(evaluatedAt);
        evaluations.insert(entity);
    }

    public List<EvaluationResult> findByLot(long lotId) {
        return evaluations.selectByLotOrdered(lotId).stream().map(EvaluationRepository::toDomain).toList();
    }

    private static EvaluationResult toDomain(EvaluationResultEntity entity) {
        return new EvaluationResult(
                entity.getId(),
                entity.getLotId(),
                entity.getBidId(),
                entity.getSupplierOrgId(),
                entity.getOutcome(),
                entity.getPriceCents(),
                entity.getReason(),
                entity.getRankNo(),
                entity.getEvaluatedAt());
    }
}
