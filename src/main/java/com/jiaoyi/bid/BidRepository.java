package com.jiaoyi.bid;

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
public class BidRepository {

    private static final String BID_COLUMNS = "id, lot_id, supplier_org_id, status, current_version, created_at, updated_at";
    private static final String REVISION_COLUMNS = "id, bid_id, lot_id, supplier_org_id, version_no, "
            + "idempotency_key, request_fingerprint, wrapped_key, iv, key_id, ciphertext, ciphertext_sha256, submitted_at";

    private static final RowMapper<Bid> BID_MAPPER = new RowMapper<>() {
        @Override
        public Bid mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new Bid(
                    rs.getLong("id"),
                    rs.getLong("lot_id"),
                    rs.getLong("supplier_org_id"),
                    BidStatus.valueOf(rs.getString("status")),
                    rs.getInt("current_version"),
                    instant(rs, "created_at"),
                    instant(rs, "updated_at"));
        }
    };

    private static final RowMapper<BidRevision> REVISION_MAPPER = new RowMapper<>() {
        @Override
        public BidRevision mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new BidRevision(
                    rs.getLong("id"),
                    rs.getLong("bid_id"),
                    rs.getLong("lot_id"),
                    rs.getLong("supplier_org_id"),
                    rs.getInt("version_no"),
                    rs.getString("idempotency_key"),
                    rs.getString("request_fingerprint"),
                    rs.getString("wrapped_key"),
                    rs.getString("iv"),
                    rs.getString("key_id"),
                    rs.getString("ciphertext"),
                    rs.getString("ciphertext_sha256"),
                    instant(rs, "submitted_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public BidRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Creates the one-bid-per-(lot,supplier) row if absent; callers then lock that row.
     *
     * Deliberately NOT "INSERT IGNORE" followed by SELECT FOR UPDATE: concurrent
     * first submissions would each hold a shared lock from the duplicate check
     * and then try to upgrade to exclusive, producing a classic InnoDB deadlock.
     * ON DUPLICATE KEY UPDATE updated_at = updated_at takes the exclusive row
     * lock directly (or waits for the winner), so concurrent retries queue safely.
     */
    public void ensureBidRow(long lotId, long supplierOrgId, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbc.update("INSERT INTO bid "
                        + "(lot_id, supplier_org_id, status, current_version, created_at, updated_at) "
                        + "VALUES (?, ?, 'PENDING', 0, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE updated_at = updated_at",
                lotId, supplierOrgId, ts, ts);
    }

    public Optional<Bid> findForUpdate(long lotId, long supplierOrgId) {
        return oneBid("SELECT " + BID_COLUMNS + " FROM bid WHERE lot_id = ? AND supplier_org_id = ? FOR UPDATE",
                lotId, supplierOrgId);
    }

    public Optional<Bid> findByLotAndSupplier(long lotId, long supplierOrgId) {
        return oneBid("SELECT " + BID_COLUMNS + " FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                lotId, supplierOrgId);
    }

    public Optional<Bid> findById(long id) {
        return oneBid("SELECT " + BID_COLUMNS + " FROM bid WHERE id = ?", id);
    }

    public List<Bid> findByLot(long lotId) {
        return jdbc.query("SELECT " + BID_COLUMNS + " FROM bid WHERE lot_id = ? ORDER BY id", BID_MAPPER, lotId);
    }

    public List<Bid> findSealedForUpdate(long lotId) {
        return jdbc.query("SELECT " + BID_COLUMNS
                        + " FROM bid WHERE lot_id = ? AND status = 'SEALED' ORDER BY id FOR UPDATE",
                BID_MAPPER, lotId);
    }

    public void updateAfterRevision(long bidId, int versionNo, Instant now) {
        int rows = jdbc.update(
                "UPDATE bid SET current_version = ?, status = 'SEALED', updated_at = ? "
                        + "WHERE id = ? AND status IN ('PENDING', 'SEALED', 'WITHDRAWN')",
                versionNo, ts(now), bidId);
        if (rows != 1) {
            throw new IllegalStateException("投标状态不允许追加新版本: bidId=" + bidId);
        }
    }

    public int markWithdrawn(long bidId, Instant now) {
        return jdbc.update(
                "UPDATE bid SET status = 'WITHDRAWN', updated_at = ? WHERE id = ? AND status = 'SEALED'",
                ts(now), bidId);
    }

    public int markOpened(long bidId, Instant now) {
        return jdbc.update(
                "UPDATE bid SET status = 'OPENED', updated_at = ? WHERE id = ? AND status = 'SEALED'",
                ts(now), bidId);
    }

    public int markEvaluated(long bidId, boolean valid, Instant now) {
        return jdbc.update(
                "UPDATE bid SET status = ?, updated_at = ? WHERE id = ? AND status = 'OPENED'",
                valid ? "VALID" : "INVALID", ts(now), bidId);
    }

    /** Locking read sees the latest committed idempotency record even under REPEATABLE READ. */
    public Optional<BidRevision> findRevisionByIdempotencyKeyForUpdate(long supplierOrgId, String key) {
        List<BidRevision> rows = jdbc.query(
                "SELECT " + REVISION_COLUMNS + " FROM bid_revision "
                        + "WHERE supplier_org_id = ? AND idempotency_key = ? FOR UPDATE",
                REVISION_MAPPER, supplierOrgId, key);
        return rows.stream().findFirst();
    }

    public Optional<BidRevision> findRevision(long bidId, int versionNo) {
        List<BidRevision> rows = jdbc.query(
                "SELECT " + REVISION_COLUMNS + " FROM bid_revision WHERE bid_id = ? AND version_no = ?",
                REVISION_MAPPER, bidId, versionNo);
        return rows.stream().findFirst();
    }

    public Optional<BidRevision> findCurrentRevision(long bidId) {
        List<BidRevision> rows = jdbc.query(
                "SELECT r.id, r.bid_id, r.lot_id, r.supplier_org_id, r.version_no, r.idempotency_key, "
                        + "r.request_fingerprint, r.wrapped_key, r.iv, r.key_id, r.ciphertext, r.ciphertext_sha256, "
                        + "r.submitted_at FROM bid_revision r JOIN bid b ON b.id = r.bid_id AND b.current_version = r.version_no "
                        + "WHERE b.id = ?",
                REVISION_MAPPER, bidId);
        return rows.stream().findFirst();
    }

    public long insertRevision(long bidId, long lotId, long supplierOrgId, int versionNo,
                               String idempotencyKey, String requestFingerprint, SealedEnvelope envelope,
                               String ciphertextSha256, Instant submittedAt) {
        org.springframework.jdbc.support.KeyHolder key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO bid_revision "
                            + "(bid_id, lot_id, supplier_org_id, version_no, idempotency_key, request_fingerprint, "
                            + "wrapped_key, iv, key_id, ciphertext, ciphertext_sha256, submitted_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setLong(1, bidId);
            ps.setLong(2, lotId);
            ps.setLong(3, supplierOrgId);
            ps.setInt(4, versionNo);
            ps.setString(5, idempotencyKey);
            ps.setString(6, requestFingerprint);
            ps.setString(7, envelope.wrappedKey());
            ps.setString(8, envelope.iv());
            ps.setString(9, envelope.keyId());
            ps.setString(10, envelope.ciphertext());
            ps.setString(11, ciphertextSha256);
            ps.setObject(12, ts(submittedAt));
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("保存投标版本后未取得主键");
        }
        return id.longValue();
    }

    private Optional<Bid> oneBid(String sql, Object... args) {
        return jdbc.query(sql, BID_MAPPER, args).stream().findFirst();
    }

    private static LocalDateTime ts(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
