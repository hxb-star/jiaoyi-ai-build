package com.jiaoyi.audit;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.AuditChainEntity;
import com.jiaoyi.persistence.entity.AuditLogEntity;
import com.jiaoyi.persistence.mapper.AuditChainMapper;
import com.jiaoyi.persistence.mapper.AuditLogMapper;

@Repository
public class AuditRepository {

    /**
     * 审计哈希链链头快照。
     *
     * @param lastSeq 最新一条审计记录的序号
     * @param lastHash 最新一条审计记录的哈希，即下一条记录的 prev_hash
     */
    public record ChainHead(long lastSeq, String lastHash) {
    }

    private final AuditChainMapper chains;
    private final AuditLogMapper entries;

    public AuditRepository(AuditChainMapper chains, AuditLogMapper entries) {
        this.chains = chains;
        this.entries = entries;
    }

    public Optional<ChainHead> findHead() {
        return Optional.ofNullable(chains.selectById(1)).map(AuditRepository::toHead);
    }

    public ChainHead lockHead() {
        AuditChainEntity head = chains.selectHeadForUpdate();
        if (head == null) {
            throw new IllegalStateException("audit_chain 未初始化");
        }
        return toHead(head);
    }

    public void updateHead(long seq, String hash) {
        int rows = chains.update(null, new LambdaUpdateWrapper<AuditChainEntity>()
                .eq(AuditChainEntity::getId, 1)
                .set(AuditChainEntity::getLastSeq, seq)
                .set(AuditChainEntity::getLastHash, hash));
        if (rows != 1) {
            throw new IllegalStateException("无法更新审计链头");
        }
    }

    public long insert(long seq, Instant occurredAt, Long actorId, String actorUsername, String action,
                       String entityType, long entityId, String detailsJson, String prevHash, String entryHash) {
        AuditLogEntity entity = new AuditLogEntity();
        entity.setSeq(seq);
        entity.setOccurredAt(occurredAt);
        entity.setActorId(actorId);
        entity.setActorUsername(actorUsername);
        entity.setAction(action);
        entity.setEntityType(entityType);
        entity.setEntityId(entityId);
        entity.setDetailsJson(detailsJson);
        entity.setPrevHash(prevHash);
        entity.setEntryHash(entryHash);
        entries.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("追加审计后未取得主键");
        }
        return entity.getId();
    }

    public List<AuditEntry> findByEntity(String entityType, long entityId) {
        return entries.selectList(new LambdaQueryWrapper<AuditLogEntity>()
                        .eq(AuditLogEntity::getEntityType, entityType)
                        .eq(AuditLogEntity::getEntityId, entityId)
                        .orderByAsc(AuditLogEntity::getSeq))
                .stream().map(AuditRepository::toDomain).toList();
    }

    public List<AuditEntry> findAllOrdered() {
        return entries.selectList(new LambdaQueryWrapper<AuditLogEntity>()
                        .orderByAsc(AuditLogEntity::getSeq))
                .stream().map(AuditRepository::toDomain).toList();
    }

    private static ChainHead toHead(AuditChainEntity entity) {
        return new ChainHead(entity.getLastSeq(), entity.getLastHash());
    }

    private static AuditEntry toDomain(AuditLogEntity entity) {
        return new AuditEntry(
                entity.getId(),
                entity.getSeq(),
                entity.getOccurredAt(),
                entity.getActorId(),
                entity.getActorUsername(),
                entity.getAction(),
                entity.getEntityType(),
                entity.getEntityId(),
                entity.getDetailsJson(),
                entity.getPrevHash(),
                entity.getEntryHash());
    }
}
