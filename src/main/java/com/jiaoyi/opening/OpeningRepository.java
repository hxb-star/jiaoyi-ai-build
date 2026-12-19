package com.jiaoyi.opening;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.persistence.entity.BidOpeningEntity;
import com.jiaoyi.persistence.mapper.BidOpeningMapper;

@Repository
public class OpeningRepository {

    private final BidOpeningMapper openings;

    public OpeningRepository(BidOpeningMapper openings) {
        this.openings = openings;
    }

    public void insert(long lotId, long bidId, int revisionNo, long supplierOrgId, OpeningOutcome outcome,
                       Long priceCents, String payloadJson, String reason, Instant openedAt) {
        BidOpeningEntity entity = new BidOpeningEntity();
        entity.setLotId(lotId);
        entity.setBidId(bidId);
        entity.setRevisionNo(revisionNo);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setOutcome(outcome.name());
        entity.setPriceCents(priceCents);
        entity.setPayloadJson(payloadJson);
        entity.setReason(reason);
        entity.setOpenedAt(openedAt);
        openings.insert(entity);
    }

    public List<OpeningRecord> findByLot(long lotId) {
        return openings.selectList(new LambdaQueryWrapper<BidOpeningEntity>()
                        .eq(BidOpeningEntity::getLotId, lotId)
                        .orderByAsc(BidOpeningEntity::getId))
                .stream().map(OpeningRepository::toDomain).toList();
    }

    private static OpeningRecord toDomain(BidOpeningEntity entity) {
        return new OpeningRecord(
                entity.getId(),
                entity.getLotId(),
                entity.getBidId(),
                entity.getRevisionNo(),
                entity.getSupplierOrgId(),
                OpeningOutcome.valueOf(entity.getOutcome()),
                entity.getPriceCents(),
                entity.getPayloadJson(),
                entity.getReason(),
                entity.getOpenedAt());
    }
}
