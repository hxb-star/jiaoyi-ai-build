package com.jiaoyi.lot;

import java.sql.ResultSet;
import java.sql.SQLException;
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
public class LotRepository {

    private static final String COLUMNS =
            "id, project_id, lot_no, name, max_price_cents, bid_deadline, publicity_seconds, "
                    + "evaluation_rule, status, published_at, opened_at, evaluated_at, publicity_end_at, "
                    + "awarded_at, archived_at, candidate_bid_id, candidate_supplier_org_id, candidate_price_cents, "
                    + "awarded_bid_id, awarded_supplier_org_id, award_price_cents, failure_reason, version, "
                    + "created_at, updated_at";

    private static final RowMapper<TenderLot> MAPPER = new RowMapper<>() {
        @Override
        public TenderLot mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new TenderLot(
                    rs.getLong("id"),
                    rs.getLong("project_id"),
                    rs.getString("lot_no"),
                    rs.getString("name"),
                    rs.getLong("max_price_cents"),
                    instant(rs, "bid_deadline"),
                    rs.getLong("publicity_seconds"),
                    rs.getString("evaluation_rule"),
                    LotStatus.valueOf(rs.getString("status")),
                    instant(rs, "published_at"),
                    instant(rs, "opened_at"),
                    instant(rs, "evaluated_at"),
                    instant(rs, "publicity_end_at"),
                    instant(rs, "awarded_at"),
                    instant(rs, "archived_at"),
                    nullableLong(rs, "candidate_bid_id"),
                    nullableLong(rs, "candidate_supplier_org_id"),
                    nullableLong(rs, "candidate_price_cents"),
                    nullableLong(rs, "awarded_bid_id"),
                    nullableLong(rs, "awarded_supplier_org_id"),
                    nullableLong(rs, "award_price_cents"),
                    rs.getString("failure_reason"),
                    rs.getLong("version"),
                    instant(rs, "created_at"),
                    instant(rs, "updated_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public LotRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long projectId, String lotNo, String name, long maxPriceCents,
                       Instant bidDeadline, long publicitySeconds, String evaluationRule, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        LocalDateTime deadline = LocalDateTime.ofInstant(bidDeadline, ZoneOffset.UTC);
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO tender_lot "
                            + "(project_id, lot_no, name, max_price_cents, bid_deadline, publicity_seconds, "
                            + "evaluation_rule, status, version, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'DRAFT', 0, ?, ?)",
                    new String[] {"id"});
            ps.setLong(1, projectId);
            ps.setString(2, lotNo);
            ps.setString(3, name);
            ps.setLong(4, maxPriceCents);
            ps.setObject(5, deadline);
            ps.setLong(6, publicitySeconds);
            ps.setString(7, evaluationRule);
            ps.setObject(8, ts);
            ps.setObject(9, ts);
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("创建标段后未取得主键");
        }
        return id.longValue();
    }

    public Optional<TenderLot> findById(long id) {
        return one("SELECT " + COLUMNS + " FROM tender_lot WHERE id = ?", id);
    }

    /** 开标、评审、评审规则决策等互斥动作使用排他锁。 */
    public Optional<TenderLot> findByIdForUpdate(long id) {
        return one("SELECT " + COLUMNS + " FROM tender_lot WHERE id = ? FOR UPDATE", id);
    }

    /**
     * 投标/撤回路径使用共享锁：多个供应商可以并发提交，但开标获得排他锁时会等待所有已进入的
     * 投标事务提交；开标提交后新来的投标会看到已关闭状态。MySQL 5.7 与 8.0 均支持该语法。
     */
    public Optional<TenderLot> findByIdForShare(long id) {
        return one("SELECT " + COLUMNS + " FROM tender_lot WHERE id = ? LOCK IN SHARE MODE", id);
    }

    public List<TenderLot> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM tender_lot ORDER BY id DESC", MAPPER);
    }

    public List<Long> findIdsByStatus(LotStatus status) {
        return jdbc.queryForList("SELECT id FROM tender_lot WHERE status = ? ORDER BY id", Long.class, status.name());
    }

    public List<Long> findIdsByStatusAndDeadlineAtOrBefore(LotStatus status, Instant deadline) {
        return jdbc.queryForList(
                "SELECT id FROM tender_lot WHERE status = ? AND bid_deadline <= ? ORDER BY id",
                Long.class, status.name(), LocalDateTime.ofInstant(deadline, ZoneOffset.UTC));
    }

    public int updateDraft(long id, String name, long maxPriceCents, Instant deadline,
                           long publicitySeconds, String evaluationRule, Instant now) {
        return jdbc.update(
                "UPDATE tender_lot SET name = ?, max_price_cents = ?, bid_deadline = ?, publicity_seconds = ?, "
                        + "evaluation_rule = ?, updated_at = ?, version = version + 1 "
                        + "WHERE id = ? AND status = 'DRAFT'",
                name, maxPriceCents, LocalDateTime.ofInstant(deadline, ZoneOffset.UTC), publicitySeconds,
                evaluationRule, LocalDateTime.ofInstant(now, ZoneOffset.UTC), id);
    }

    public int markPublished(long id, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'PUBLISHED', published_at = ?, updated_at = ?, "
                        + "version = version + 1 WHERE id = ? AND status = 'DRAFT'",
                ts, ts, id);
    }

    public int markOpened(long id, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'OPENED', opened_at = ?, updated_at = ?, "
                        + "version = version + 1 WHERE id = ? AND status = 'PUBLISHED'",
                ts, ts, id);
    }

    public int markEvaluated(long id, Instant now, long candidateBidId, long candidateSupplierOrgId,
                             long candidatePriceCents) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'EVALUATED', evaluated_at = ?, candidate_bid_id = ?, "
                        + "candidate_supplier_org_id = ?, candidate_price_cents = ?, failure_reason = NULL, "
                        + "updated_at = ?, version = version + 1 WHERE id = ? AND status = 'OPENED'",
                ts, candidateBidId, candidateSupplierOrgId, candidatePriceCents, ts, id);
    }

    public int markFailed(long id, Instant now, String reason) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'FAILED', evaluated_at = ?, failure_reason = ?, "
                        + "candidate_bid_id = NULL, candidate_supplier_org_id = NULL, candidate_price_cents = NULL, "
                        + "updated_at = ?, version = version + 1 WHERE id = ? AND status = 'OPENED'",
                ts, reason, ts, id);
    }

    public int startPublicity(long id, Instant now, Instant publicityEndAt) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'PUBLICITY', publicity_end_at = ?, updated_at = ?, "
                        + "version = version + 1 WHERE id = ? AND status = 'EVALUATED' AND candidate_bid_id IS NOT NULL",
                LocalDateTime.ofInstant(publicityEndAt, ZoneOffset.UTC), ts, id);
    }

    public int markAwarded(long id, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        return jdbc.update(
                "UPDATE tender_lot SET status = 'AWARDED', awarded_at = ?, awarded_bid_id = candidate_bid_id, "
                        + "awarded_supplier_org_id = candidate_supplier_org_id, award_price_cents = candidate_price_cents, "
                        + "updated_at = ?, version = version + 1 "
                        + "WHERE id = ? AND status = 'PUBLICITY' AND candidate_bid_id IS NOT NULL",
                ts, ts, id);
    }

    public int markArchived(long id, LotStatus expectedStatus, Instant now) {
        return jdbc.update(
                "UPDATE tender_lot SET status = 'ARCHIVED', archived_at = ?, updated_at = ?, "
                        + "version = version + 1 WHERE id = ? AND status = ?",
                LocalDateTime.ofInstant(now, ZoneOffset.UTC), LocalDateTime.ofInstant(now, ZoneOffset.UTC),
                id, expectedStatus.name());
    }

    private Optional<TenderLot> one(String sql, Object... args) {
        List<TenderLot> rows = jdbc.query(sql, MAPPER, args);
        return rows.stream().findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
