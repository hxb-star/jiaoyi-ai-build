package com.jiaoyi.audit;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {

    public record ChainHead(long lastSeq, String lastHash) {
    }

    private static final RowMapper<AuditEntry> MAPPER = (rs, rowNum) -> {
        long actorIdValue = rs.getLong("actor_id");
        Long actorId = rs.wasNull() ? null : actorIdValue;
        LocalDateTime occurred = rs.getObject("occurred_at", LocalDateTime.class);
        return new AuditEntry(
                rs.getLong("id"),
                rs.getLong("seq"),
                occurred.toInstant(ZoneOffset.UTC),
                actorId,
                rs.getString("actor_username"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getLong("entity_id"),
                rs.getString("details_json"),
                rs.getString("prev_hash"),
                rs.getString("entry_hash"));
    };

    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ChainHead> findHead() {
        return jdbc.query("SELECT last_seq, last_hash FROM audit_chain WHERE id = 1",
                (rs, rowNum) -> new ChainHead(rs.getLong("last_seq"), rs.getString("last_hash")))
                .stream().findFirst();
    }

    public ChainHead lockHead() {
        return jdbc.query("SELECT last_seq, last_hash FROM audit_chain WHERE id = 1 FOR UPDATE",
                        (rs, rowNum) -> new ChainHead(rs.getLong("last_seq"), rs.getString("last_hash")))
                .stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("audit_chain 未初始化"));
    }

    public void updateHead(long seq, String hash) {
        int rows = jdbc.update("UPDATE audit_chain SET last_seq = ?, last_hash = ? WHERE id = 1", seq, hash);
        if (rows != 1) {
            throw new IllegalStateException("无法更新审计链头");
        }
    }

    public long insert(long seq, Instant occurredAt, Long actorId, String actorUsername, String action,
                       String entityType, long entityId, String detailsJson, String prevHash, String entryHash) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO audit_log "
                            + "(seq, occurred_at, actor_id, actor_username, action, entity_type, entity_id, "
                            + "details_json, prev_hash, entry_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, seq);
            ps.setObject(2, LocalDateTime.ofInstant(occurredAt, ZoneOffset.UTC));
            if (actorId == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, actorId);
            }
            ps.setString(4, actorUsername);
            ps.setString(5, action);
            ps.setString(6, entityType);
            ps.setLong(7, entityId);
            ps.setString(8, detailsJson);
            ps.setString(9, prevHash);
            ps.setString(10, entryHash);
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("追加审计后未取得主键");
        }
        return id.longValue();
    }

    public List<AuditEntry> findByEntity(String entityType, long entityId) {
        return jdbc.query(
                "SELECT id, seq, occurred_at, actor_id, actor_username, action, entity_type, entity_id, "
                        + "details_json, prev_hash, entry_hash FROM audit_log "
                        + "WHERE entity_type = ? AND entity_id = ? ORDER BY seq",
                MAPPER, entityType, entityId);
    }

    public List<AuditEntry> findAllOrdered() {
        return jdbc.query(
                "SELECT id, seq, occurred_at, actor_id, actor_username, action, entity_type, entity_id, "
                        + "details_json, prev_hash, entry_hash FROM audit_log ORDER BY seq",
                MAPPER);
    }
}
