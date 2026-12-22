package com.jiaoyi.audit;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;

/**
 * 只追加、以哈希链串联的审计记录。
 *
 * 每条记录都与产生它的业务事务一同提交或回滚。
 * 所有追加操作都在 MySQL 的唯一链头行上串行化，因此即使多个聚合同时发生变化，
 * 序号顺序与前一条哈希也始终一致。
 *
 * 生产环境应只给应用运行时数据库账号授予审计表的 SELECT/INSERT 权限
 * （与 DBA 账号分离）。当前本地演示账号为了建表和测试清理拥有更宽的权限；
 * 这类账号执行的 UPDATE/DELETE 仍可由 verify() 检出，但数据库角色无法阻止。
 */
@Service
public class AuditService {

    public static final String ENTITY_LOT = "TENDER_LOT";
    private static final String ZERO_HASH = "0".repeat(64);

    private final AuditRepository repository;
    private final ObjectMapper objectMapper;
    private final TimeSource timeSource;

    public AuditService(AuditRepository repository, ObjectMapper objectMapper, TimeSource timeSource) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.timeSource = timeSource;
    }

    /**
     * 必须在调用方的事务内执行。如果业务变更回滚，
     * 审计插入和链头更新也会随之回滚。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(long lotId, Actor actor, AuditAction action, Map<String, Object> details) {
        appendEntity(ENTITY_LOT, lotId, actor, action, details);
    }

    /**
     * 向全局审计链追加任意实体类型的事件。资金对账批次等非标段实体复用同一条链，
     * 保持 seq 连续、哈希算法不变；标段事件仍由 {@link #append(long, Actor, AuditAction, Map)} 写入。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void appendEntity(String entityType, long entityId, Actor actor, AuditAction action,
                             Map<String, Object> details) {
        AuditRepository.ChainHead head = repository.lockHead();
        long seq = head.lastSeq() + 1;
        Instant occurredAt = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        String actorId = actor.id() == null ? "" : Long.toString(actor.id());
        String detailsJson;
        try {
            detailsJson = objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法序列化审计详情", e);
        }
        String actionCode = action.code();
        String entryHash = hash(seq, occurredAt, actorId, actor.username(), actionCode, entityType, entityId,
                detailsJson, head.lastHash());
        repository.insert(seq, occurredAt, actor.id(), actor.username(), actionCode, entityType, entityId,
                detailsJson, head.lastHash(), entryHash);
        repository.updateHead(seq, entryHash);
    }

    @Transactional(readOnly = true)
    public List<AuditEntry> findForLot(long lotId) {
        return repository.findByEntity(ENTITY_LOT, lotId);
    }

    @Transactional(readOnly = true)
    public String currentHeadHash() {
        return repository.findHead().map(AuditRepository.ChainHead::lastHash).orElse(ZERO_HASH);
    }

    /**
     * 为稍后才追加相关事件的事务预先固定全局链头
     * （例如归档快照 + LOT_ARCHIVED）。行锁会一直持有到事务提交，
     * 因此其他标段的审计事件无法穿插进来，使预先固定的哈希
     * 与新事件的直接前驱不一致。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String lockHeadForCurrentTransaction() {
        return repository.lockHead().lastHash();
    }

    /**
     * REPEATABLE_READ 让两次读取（先读全部记录，再读链头）共享同一个
     * 一致的 InnoDB 快照。在 READ_COMMITTED 下，若两次读取之间发生并发追加，
     * 可能被误判为尾部缺失。校验使用一致性读，因此不会阻塞写入方。
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuditVerification verify() {
        List<AuditEntry> entries = repository.findAllOrdered();
        String prev = ZERO_HASH;
        long expectedSeq = 1;
        Long brokenAt = null;
        for (AuditEntry entry : entries) {
            if (entry.seq() != expectedSeq) {
                brokenAt = expectedSeq;
                break;
            }
            String actorId = entry.actorId() == null ? "" : Long.toString(entry.actorId());
            String expectedHash = hash(entry.seq(), entry.occurredAt(), actorId, entry.actorUsername(),
                    entry.action(), entry.entityType(), entry.entityId(), entry.detailsJson(), prev);
            if (!prev.equals(entry.prevHash()) || !expectedHash.equals(entry.entryHash())) {
                brokenAt = entry.seq();
                break;
            }
            prev = entry.entryHash();
            expectedSeq++;
        }
        if (brokenAt == null) {
            AuditRepository.ChainHead head = repository.findHead().orElse(null);
            if (head == null || head.lastSeq() != expectedSeq - 1 || !head.lastHash().equals(prev)) {
                brokenAt = expectedSeq;
            }
        }
        return new AuditVerification(brokenAt == null, entries.size(), brokenAt, prev);
    }

    private static String hash(long seq, Instant occurredAt, String actorId, String actorUsername,
                               String action, String entityType, long entityId, String detailsJson, String prevHash) {
        String material = String.join("\n",
                Long.toString(seq),
                occurredAt.toString(),
                actorId,
                actorUsername,
                action,
                entityType,
                Long.toString(entityId),
                detailsJson,
                prevHash);
        return Hashes.sha256Hex(material);
    }
}
