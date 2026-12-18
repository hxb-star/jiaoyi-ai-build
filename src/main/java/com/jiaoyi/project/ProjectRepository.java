package com.jiaoyi.project;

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
public class ProjectRepository {

    private static final RowMapper<TenderProject> MAPPER = new RowMapper<>() {
        @Override
        public TenderProject mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new TenderProject(
                    rs.getLong("id"),
                    rs.getString("project_no"),
                    rs.getString("region_code"),
                    rs.getString("name"),
                    rs.getString("description"),
                    rs.getLong("purchaser_org_id"),
                    rs.getLong("created_by"),
                    instant(rs, "created_at"),
                    instant(rs, "updated_at"));
        }
    };

    private final JdbcTemplate jdbc;

    public ProjectRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String projectNo, String regionCode, String name, String description,
                       long purchaserOrgId, long createdBy, Instant now) {
        LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO tender_project "
                            + "(project_no, region_code, name, description, purchaser_org_id, created_by, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, projectNo);
            ps.setString(2, regionCode);
            ps.setString(3, name);
            ps.setString(4, description);
            ps.setLong(5, purchaserOrgId);
            ps.setLong(6, createdBy);
            ps.setObject(7, ts);
            ps.setObject(8, ts);
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("创建项目后未取得主键");
        }
        return id.longValue();
    }

    public Optional<TenderProject> findById(long id) {
        List<TenderProject> rows = jdbc.query(
                "SELECT id, project_no, region_code, name, description, purchaser_org_id, created_by, "
                        + "created_at, updated_at FROM tender_project WHERE id = ?",
                MAPPER, id);
        return rows.stream().findFirst();
    }

    public List<TenderProject> findAll() {
        return jdbc.query(
                "SELECT id, project_no, region_code, name, description, purchaser_org_id, created_by, "
                        + "created_at, updated_at FROM tender_project ORDER BY id DESC",
                MAPPER);
    }

    public int updateDraft(long id, String name, String description, Instant now) {
        return jdbc.update(
                "UPDATE tender_project SET name = ?, description = ?, updated_at = ? WHERE id = ?",
                name, description, LocalDateTime.ofInstant(now, ZoneOffset.UTC), id);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
