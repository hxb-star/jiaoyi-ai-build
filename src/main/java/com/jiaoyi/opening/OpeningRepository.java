package com.jiaoyi.opening;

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
public class OpeningRepository {

    private static final RowMapper<OpeningRecord> MAPPER = new RowMapper<>() {
        @Override
        public OpeningRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            long priceValue = rs.getLong("price_cents");
            Long price = rs.wasNull() ? null : priceValue;
            return new OpeningRecord(
                    rs.getLong("id"),
                    rs.getLong("lot_id"),
                    rs.getLong("bid_id"),
                    rs.getInt("revision_no"),
                    rs.getLong("supplier_org_id"),
                    OpeningOutcome.valueOf(rs.getString("outcome")),
                    price,
                    rs.getString("payload_json"),
                    rs.getString("reason"),
                    instant(rs, "opened_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public OpeningRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long lotId, long bidId, int revisionNo, long supplierOrgId, OpeningOutcome outcome,
                       Long priceCents, String payloadJson, String reason, Instant openedAt) {
        jdbc.update(
                "INSERT INTO bid_opening "
                        + "(lot_id, bid_id, revision_no, supplier_org_id, outcome, price_cents, payload_json, reason, opened_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                lotId, bidId, revisionNo, supplierOrgId, outcome.name(), priceCents, payloadJson, reason,
                LocalDateTime.ofInstant(openedAt, ZoneOffset.UTC));
    }

    public List<OpeningRecord> findByLot(long lotId) {
        return jdbc.query(
                "SELECT id, lot_id, bid_id, revision_no, supplier_org_id, outcome, price_cents, payload_json, "
                        + "reason, opened_at FROM bid_opening WHERE lot_id = ? ORDER BY id",
                MAPPER, lotId);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
