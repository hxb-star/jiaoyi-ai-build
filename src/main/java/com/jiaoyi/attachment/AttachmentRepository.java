package com.jiaoyi.attachment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.AttachmentEntity;
import com.jiaoyi.persistence.mapper.AttachmentMapper;

/**
 * 附件元数据仓储：所有状态迁移都带“期望当前状态”条件，避免并发重复迁移。
 */
@Repository
public class AttachmentRepository {

    private final AttachmentMapper attachments;

    public AttachmentRepository(AttachmentMapper attachments) {
        this.attachments = attachments;
    }

    /** 写入一条 PENDING 上传意图并返回附件 ID。 */
    public long insertPending(long lotId, AttachmentKind kind, long ownerOrgId, long uploadedBy,
                              String originalName, String contentType, long sizeBytes, String sha256,
                              String objectKey, Instant now) {
        AttachmentEntity entity = new AttachmentEntity();
        entity.setLotId(lotId);
        entity.setKind(kind.name());
        entity.setOwnerOrgId(ownerOrgId);
        entity.setUploadedBy(uploadedBy);
        entity.setOriginalName(originalName);
        entity.setContentType(contentType);
        entity.setSizeBytes(sizeBytes);
        entity.setSha256(sha256);
        entity.setObjectKey(objectKey);
        entity.setStatus(AttachmentStatus.PENDING.name());
        entity.setCreatedAt(now);
        attachments.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建附件上传意图后未取得主键");
        }
        return entity.getId();
    }

    public Optional<Attachment> findById(long id) {
        return Optional.ofNullable(attachments.selectById(id)).map(AttachmentRepository::toDomain);
    }

    public Optional<Attachment> findByIdForUpdate(long id) {
        return Optional.ofNullable(attachments.selectByIdForUpdate(id)).map(AttachmentRepository::toDomain);
    }

    public Optional<Attachment> findByBidRevisionId(long bidRevisionId) {
        return Optional.ofNullable(attachments.selectOne(new LambdaQueryWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getBidRevisionId, bidRevisionId))).map(AttachmentRepository::toDomain);
    }

    public List<Attachment> findByLot(long lotId) {
        return attachments.selectList(new LambdaQueryWrapper<AttachmentEntity>()
                        .eq(AttachmentEntity::getLotId, lotId)
                        .orderByAsc(AttachmentEntity::getId))
                .stream().map(AttachmentRepository::toDomain).toList();
    }

    public List<Attachment> findReadyTender(long lotId) {
        return attachments.selectList(new LambdaQueryWrapper<AttachmentEntity>()
                        .eq(AttachmentEntity::getLotId, lotId)
                        .eq(AttachmentEntity::getKind, AttachmentKind.TENDER.name())
                        .eq(AttachmentEntity::getStatus, AttachmentStatus.READY.name())
                        .orderByAsc(AttachmentEntity::getId))
                .stream().map(AttachmentRepository::toDomain).toList();
    }

    public int countTenderActive(long lotId) {
        Long count = attachments.selectCount(new LambdaQueryWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getLotId, lotId)
                .eq(AttachmentEntity::getKind, AttachmentKind.TENDER.name())
                .ne(AttachmentEntity::getStatus, AttachmentStatus.DELETED.name()));
        return count == null ? 0 : Math.toIntExact(count);
    }

    public int countPendingTender(long lotId) {
        Long count = attachments.selectCount(new LambdaQueryWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getLotId, lotId)
                .eq(AttachmentEntity::getKind, AttachmentKind.TENDER.name())
                .eq(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name()));
        return count == null ? 0 : Math.toIntExact(count);
    }

    /** 按主键升序列出创建时间早于截止时间且仍为 PENDING 的附件，用于回收过期上传意图。 */
    public List<Attachment> findStalePending(Instant cutoff, int limit) {
        return attachments.selectList(new LambdaQueryWrapper<AttachmentEntity>()
                        .eq(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name())
                        .lt(AttachmentEntity::getCreatedAt, cutoff)
                        .orderByAsc(AttachmentEntity::getId)
                        .last("LIMIT " + limit))
                .stream().map(AttachmentRepository::toDomain).toList();
    }

    /** 统计某供应商在指定标段下尚未确认完成的投标附件上传意图数量。 */
    public int countPendingBidByOwner(long lotId, long ownerOrgId) {
        Long count = attachments.selectCount(new LambdaQueryWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getLotId, lotId)
                .eq(AttachmentEntity::getKind, AttachmentKind.BID.name())
                .eq(AttachmentEntity::getOwnerOrgId, ownerOrgId)
                .eq(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name()));
        return count == null ? 0 : Math.toIntExact(count);
    }

    /** 仅把仍为 PENDING 的附件标记为 DELETED，避免误删已经确认完成或正在使用的附件。 */
    public int markDeletedIfPending(long id) {
        return attachments.update(null, new LambdaUpdateWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getId, id)
                .eq(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name())
                .set(AttachmentEntity::getStatus, AttachmentStatus.DELETED.name()));
    }

    /** 仅把仍为 PENDING 的附件标记为 READY，并写入最终对象键。 */
    public int markReadyIfPending(long id, String finalObjectKey, Instant now) {
        return attachments.update(null, new LambdaUpdateWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getId, id)
                .eq(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name())
                .set(AttachmentEntity::getStatus, AttachmentStatus.READY.name())
                .set(AttachmentEntity::getObjectKey, finalObjectKey)
                .set(AttachmentEntity::getCompletedAt, now));
    }

    /** 仅允许删除仍在草稿期的 PENDING/READY 招标附件。 */
    public int markDeletedIfAllowed(long id) {
        return attachments.update(null, new LambdaUpdateWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getId, id)
                .in(AttachmentEntity::getStatus, AttachmentStatus.PENDING.name(),
                        AttachmentStatus.READY.name())
                .set(AttachmentEntity::getStatus, AttachmentStatus.DELETED.name()));
    }

    /** 仅把 READY 且尚未绑定的投标附件绑定到指定投标版本。 */
    public int bindToRevision(long id, long bidRevisionId) {
        return attachments.update(null, new LambdaUpdateWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getId, id)
                .eq(AttachmentEntity::getStatus, AttachmentStatus.READY.name())
                .isNull(AttachmentEntity::getBidRevisionId)
                .set(AttachmentEntity::getStatus, AttachmentStatus.BOUND.name())
                .set(AttachmentEntity::getBidRevisionId, bidRevisionId));
    }

    /** 仅把已经绑定的投标附件标记为 OPENED，并写入开标后披露的文件密钥与向量。 */
    public int markOpened(long id, String fileKey, String fileIv, Instant now) {
        return attachments.update(null, new LambdaUpdateWrapper<AttachmentEntity>()
                .eq(AttachmentEntity::getId, id)
                .eq(AttachmentEntity::getStatus, AttachmentStatus.BOUND.name())
                .isNull(AttachmentEntity::getFileKey)
                .set(AttachmentEntity::getStatus, AttachmentStatus.OPENED.name())
                .set(AttachmentEntity::getFileKey, fileKey)
                .set(AttachmentEntity::getFileIv, fileIv)
                .set(AttachmentEntity::getOpenedAt, now));
    }

    /** 按主键升序列出已经完成开标校验的投标附件。 */
    public List<Attachment> findOpenedBid(long lotId) {
        return attachments.selectList(new LambdaQueryWrapper<AttachmentEntity>()
                        .eq(AttachmentEntity::getLotId, lotId)
                        .eq(AttachmentEntity::getKind, AttachmentKind.BID.name())
                        .eq(AttachmentEntity::getStatus, AttachmentStatus.OPENED.name())
                        .orderByAsc(AttachmentEntity::getId))
                .stream().map(AttachmentRepository::toDomain).toList();
    }

    private static Attachment toDomain(AttachmentEntity entity) {
        return new Attachment(
                entity.getId(),
                entity.getLotId(),
                AttachmentKind.valueOf(entity.getKind()),
                entity.getOwnerOrgId(),
                entity.getUploadedBy(),
                entity.getOriginalName(),
                entity.getContentType(),
                entity.getSizeBytes(),
                entity.getSha256(),
                entity.getObjectKey(),
                AttachmentStatus.valueOf(entity.getStatus()),
                entity.getBidRevisionId(),
                entity.getFileKey(),
                entity.getFileIv(),
                entity.getCreatedAt(),
                entity.getCompletedAt(),
                entity.getOpenedAt());
    }
}
