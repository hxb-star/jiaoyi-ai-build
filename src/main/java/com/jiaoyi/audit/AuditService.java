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
 * Append-only, hash-chained audit trail.
 *
 * Each entry commits or rolls back with the business transaction that produced it.
 * All appends serialize on the single chain-head row in MySQL, so sequence order
 * and the previous hash always agree even when multiple aggregates change at once.
 *
 * Production should grant the application's runtime DB account only SELECT/INSERT
 * on audit tables (separate from the DBA account). This local demo account has
 * broader privileges for schema setup/test cleanup; an UPDATE/DELETE by such an
 * account is still detectable by verify(), though not prevented by the database role.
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
     * Must run inside the caller's transaction. If the business change rolls back,
     * the audit insert and chain-head update roll back with it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(long lotId, Actor actor, String action, Map<String, Object> details) {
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
        String entryHash = hash(seq, occurredAt, actorId, actor.username(), action, ENTITY_LOT, lotId,
                detailsJson, head.lastHash());
        repository.insert(seq, occurredAt, actor.id(), actor.username(), action, ENTITY_LOT, lotId,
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
     * Pin the global chain head for a transaction that will append a related
     * event later (for example archive snapshot + LOT_ARCHIVED). The row lock is
     * held until commit, so no other lot's audit event can interleave and make
     * the pinned hash differ from the new event's immediate predecessor.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String lockHeadForCurrentTransaction() {
        return repository.lockHead().lastHash();
    }

    /**
     * REPEATABLE_READ gives the two reads (all entries, then chain head) one
     * consistent InnoDB snapshot. Under READ_COMMITTED a concurrent append
     * between those reads could falsely look like a missing tail. Verification
     * remains non-blocking for writers because it uses a consistent read.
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
