package com.jiaoyi.organization;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrganizationRepository {

    private final JdbcTemplate jdbc;

    public OrganizationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Organization> findById(long id) {
        List<Organization> rows = jdbc.query(
                "SELECT id, region_code, name, org_type, credit_code, enabled "
                        + "FROM organization WHERE id = ?",
                (rs, rowNum) -> new Organization(
                        rs.getLong("id"),
                        rs.getString("region_code"),
                        rs.getString("name"),
                        rs.getString("org_type"),
                        rs.getString("credit_code"),
                        rs.getInt("enabled") == 1),
                id);
        return rows.stream().findFirst();
    }

    public String nameOf(long id) {
        return findById(id).map(Organization::name).orElse("未知组织#" + id);
    }
}
