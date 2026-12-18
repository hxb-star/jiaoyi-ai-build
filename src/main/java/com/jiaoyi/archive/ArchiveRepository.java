package com.jiaoyi.archive;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class ArchiveRepository {

    private static final RowMapper<ArchiveRecord> MAPPER = new RowMapper<>() {
        @Override
        public ArchiveRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new ArchiveRecord(
                    rs.getLong("lot_id"),
                    rs.getString("snapshot_json"),
                    rs.getString("snapshot_sha256"),
                    rs.getString("audit_head_hash"),
                    rs.getLong("created_by"),
                    instant(rs, "created_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public ArchiveRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long lotId, String snapshotJson, String snapshotSha256, String auditHeadHash,
                       long createdBy, Instant createdAt) {
        jdbc.update(
                "INSERT INTO archive_record (lot_id, snapshot_json, snapshot_sha256, audit_head_hash, created_by, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                lotId, snapshotJson, snapshotSha256, auditHeadHash, createdBy,
                LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    }

    public Optional<ArchiveRecord> findById(long lotId) {
        List<ArchiveRecord> rows = jdbc.query(
                "SELECT lot_id, snapshot_json, snapshot_sha256, audit_head_hash, created_by, created_at "
                        + "FROM archive_record WHERE lot_id = ?",
                MAPPER, lotId);
        return rows.stream().findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
