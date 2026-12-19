package com.jiaoyi.bid;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.BidEntity;
import com.jiaoyi.persistence.entity.BidRevisionEntity;
import com.jiaoyi.persistence.mapper.BidMapper;
import com.jiaoyi.persistence.mapper.BidRevisionMapper;

@Repository
public class BidRepository {

    private final BidMapper bids;
    private final BidRevisionMapper revisions;

    public BidRepository(BidMapper bids, BidRevisionMapper revisions) {
        this.bids = bids;
        this.revisions = revisions;
    }

    /**
     * 如果不存在，则创建每个（标段，供应商）组合唯一的一条投标记录；调用方随后锁定该行。
     * UPSERT 的并发语义见 {@link BidMapper#insertOrTouchExisting(BidEntity)}。
     */
    public void ensureBidRow(long lotId, long supplierOrgId, Instant now) {
        BidEntity entity = new BidEntity();
        entity.setLotId(lotId);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setStatus(BidStatus.PENDING.name());
        entity.setCurrentVersion(0);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        bids.insertOrTouchExisting(entity);
    }

    public Optional<Bid> findForUpdate(long lotId, long supplierOrgId) {
        return Optional.ofNullable(bids.selectForUpdate(lotId, supplierOrgId)).map(BidRepository::toBid);
    }

    public Optional<Bid> findByLotAndSupplier(long lotId, long supplierOrgId) {
        BidEntity entity = bids.selectOne(new LambdaQueryWrapper<BidEntity>()
                .eq(BidEntity::getLotId, lotId)
                .eq(BidEntity::getSupplierOrgId, supplierOrgId));
        return Optional.ofNullable(entity).map(BidRepository::toBid);
    }

    public Optional<Bid> findById(long id) {
        return Optional.ofNullable(bids.selectById(id)).map(BidRepository::toBid);
    }

    public List<Bid> findByLot(long lotId) {
        return bids.selectList(new LambdaQueryWrapper<BidEntity>()
                        .eq(BidEntity::getLotId, lotId)
                        .orderByAsc(BidEntity::getId))
                .stream().map(BidRepository::toBid).toList();
    }

    public List<Bid> findSealedForUpdate(long lotId) {
        return bids.selectSealedForUpdate(lotId).stream().map(BidRepository::toBid).toList();
    }

    public void updateAfterRevision(long bidId, int versionNo, Instant now) {
        int rows = bids.update(null, new LambdaUpdateWrapper<BidEntity>()
                .eq(BidEntity::getId, bidId)
                .in(BidEntity::getStatus, BidStatus.PENDING.name(), BidStatus.SEALED.name(),
                        BidStatus.WITHDRAWN.name())
                .set(BidEntity::getCurrentVersion, versionNo)
                .set(BidEntity::getStatus, BidStatus.SEALED.name())
                .set(BidEntity::getUpdatedAt, now));
        if (rows != 1) {
            throw new IllegalStateException("投标状态不允许追加新版本: bidId=" + bidId);
        }
    }

    public int markWithdrawn(long bidId, Instant now) {
        return bids.update(null, new LambdaUpdateWrapper<BidEntity>()
                .eq(BidEntity::getId, bidId)
                .eq(BidEntity::getStatus, BidStatus.SEALED.name())
                .set(BidEntity::getStatus, BidStatus.WITHDRAWN.name())
                .set(BidEntity::getUpdatedAt, now));
    }

    public int markOpened(long bidId, Instant now) {
        return bids.update(null, new LambdaUpdateWrapper<BidEntity>()
                .eq(BidEntity::getId, bidId)
                .eq(BidEntity::getStatus, BidStatus.SEALED.name())
                .set(BidEntity::getStatus, BidStatus.OPENED.name())
                .set(BidEntity::getUpdatedAt, now));
    }

    public int markEvaluated(long bidId, boolean valid, Instant now) {
        return bids.update(null, new LambdaUpdateWrapper<BidEntity>()
                .eq(BidEntity::getId, bidId)
                .eq(BidEntity::getStatus, BidStatus.OPENED.name())
                .set(BidEntity::getStatus, (valid ? BidStatus.VALID : BidStatus.INVALID).name())
                .set(BidEntity::getUpdatedAt, now));
    }

    public Optional<BidRevision> findRevisionByIdempotencyKeyForUpdate(long supplierOrgId, String key) {
        return Optional.ofNullable(revisions.selectByIdempotencyKeyForUpdate(supplierOrgId, key))
                .map(BidRepository::toRevision);
    }

    public Optional<BidRevision> findRevision(long bidId, int versionNo) {
        BidRevisionEntity entity = revisions.selectOne(new LambdaQueryWrapper<BidRevisionEntity>()
                .eq(BidRevisionEntity::getBidId, bidId)
                .eq(BidRevisionEntity::getVersionNo, versionNo));
        return Optional.ofNullable(entity).map(BidRepository::toRevision);
    }

    public Optional<BidRevision> findCurrentRevision(long bidId) {
        return Optional.ofNullable(revisions.selectCurrentByBidId(bidId)).map(BidRepository::toRevision);
    }

    public long insertRevision(long bidId, long lotId, long supplierOrgId, int versionNo,
                               String idempotencyKey, String requestFingerprint, SealedEnvelope envelope,
                               String ciphertextSha256, Instant submittedAt) {
        BidRevisionEntity entity = new BidRevisionEntity();
        entity.setBidId(bidId);
        entity.setLotId(lotId);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setVersionNo(versionNo);
        entity.setIdempotencyKey(idempotencyKey);
        entity.setRequestFingerprint(requestFingerprint);
        entity.setWrappedKey(envelope.wrappedKey());
        entity.setIv(envelope.iv());
        entity.setKeyId(envelope.keyId());
        entity.setCiphertext(envelope.ciphertext());
        entity.setCiphertextSha256(ciphertextSha256);
        entity.setSubmittedAt(submittedAt);
        revisions.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("保存投标版本后未取得主键");
        }
        return entity.getId();
    }

    private static Bid toBid(BidEntity entity) {
        return new Bid(
                entity.getId(),
                entity.getLotId(),
                entity.getSupplierOrgId(),
                BidStatus.valueOf(entity.getStatus()),
                entity.getCurrentVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private static BidRevision toRevision(BidRevisionEntity entity) {
        return new BidRevision(
                entity.getId(),
                entity.getBidId(),
                entity.getLotId(),
                entity.getSupplierOrgId(),
                entity.getVersionNo(),
                entity.getIdempotencyKey(),
                entity.getRequestFingerprint(),
                entity.getWrappedKey(),
                entity.getIv(),
                entity.getKeyId(),
                entity.getCiphertext(),
                entity.getCiphertextSha256(),
                entity.getSubmittedAt());
    }
}
