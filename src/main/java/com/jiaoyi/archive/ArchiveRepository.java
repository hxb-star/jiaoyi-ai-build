package com.jiaoyi.archive;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.jiaoyi.persistence.entity.ArchiveRecordEntity;
import com.jiaoyi.persistence.mapper.ArchiveRecordMapper;

@Repository
public class ArchiveRepository {

    private final ArchiveRecordMapper archives;

    public ArchiveRepository(ArchiveRecordMapper archives) {
        this.archives = archives;
    }

    public void insert(long lotId, String snapshotJson, String snapshotSha256, String auditHeadHash,
                       long createdBy, Instant createdAt) {
        ArchiveRecordEntity entity = new ArchiveRecordEntity();
        entity.setLotId(lotId);
        entity.setSnapshotJson(snapshotJson);
        entity.setSnapshotSha256(snapshotSha256);
        entity.setAuditHeadHash(auditHeadHash);
        entity.setCreatedBy(createdBy);
        entity.setCreatedAt(createdAt);
        archives.insert(entity);
    }

    public Optional<ArchiveRecord> findById(long lotId) {
        return Optional.ofNullable(archives.selectById(lotId)).map(ArchiveRepository::toDomain);
    }

    private static ArchiveRecord toDomain(ArchiveRecordEntity entity) {
        return new ArchiveRecord(
                entity.getLotId(),
                entity.getSnapshotJson(),
                entity.getSnapshotSha256(),
                entity.getAuditHeadHash(),
                entity.getCreatedBy(),
                entity.getCreatedAt());
    }
}
