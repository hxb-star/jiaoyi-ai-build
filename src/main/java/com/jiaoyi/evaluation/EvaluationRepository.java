package com.jiaoyi.evaluation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class EvaluationRepository {

    private static final RowMapper<EvaluationResult> MAPPER = new RowMapper<>() {
        @Override
        public EvaluationResult mapRow(ResultSet rs, int rowNum) throws SQLException {
            long priceValue = rs.getLong("price_cents");
            Long price = rs.wasNull() ? null : priceValue;
            int rankValue = rs.getInt("rank_no");
            Integer rank = rs.wasNull() ? null : rankValue;
            return new EvaluationResult(
                    rs.getLong("id"),
                    rs.getLong("lot_id"),
                    rs.getLong("bid_id"),
                    rs.getLong("supplier_org_id"),
                    rs.getString("outcome"),
                    price,
                    rs.getString("reason"),
                    rank,
                    instant(rs, "evaluated_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public EvaluationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long lotId, long bidId, long supplierOrgId, String outcome, Long priceCents,
                       String reason, Integer rankNo, Instant evaluatedAt) {
        jdbc.update(
                "INSERT INTO evaluation_result "
                        + "(lot_id, bid_id, supplier_org_id, outcome, price_cents, reason, rank_no, evaluated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                lotId, bidId, supplierOrgId, outcome, priceCents, reason, rankNo,
                LocalDateTime.ofInstant(evaluatedAt, ZoneOffset.UTC));
    }

    public List<EvaluationResult> findByLot(long lotId) {
        return jdbc.query(
                "SELECT id, lot_id, bid_id, supplier_org_id, outcome, price_cents, reason, rank_no, evaluated_at "
                        + "FROM evaluation_result WHERE lot_id = ? "
                        + "ORDER BY CASE WHEN rank_no IS NULL THEN 1 ELSE 0 END, rank_no, bid_id",
                MAPPER, lotId);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
