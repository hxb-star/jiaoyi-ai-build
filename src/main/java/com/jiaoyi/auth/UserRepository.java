package com.jiaoyi.auth;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private static final RowMapper<UserAccount> MAPPER = new RowMapper<>() {
        @Override
        public UserAccount mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new UserAccount(
                    rs.getLong("id"),
                    rs.getString("username"),
                    rs.getString("password_hash"),
                    rs.getString("display_name"),
                    Role.valueOf(rs.getString("role")),
                    rs.getLong("org_id"),
                    rs.getInt("enabled") == 1);
        }
    };

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserAccount> findByUsername(String username) {
        List<UserAccount> rows = jdbc.query(
                "SELECT id, username, password_hash, display_name, role, org_id, enabled "
                        + "FROM sys_user WHERE username = ?",
                MAPPER, username);
        return rows.stream().findFirst();
    }

    public Optional<UserAccount> findById(long id) {
        List<UserAccount> rows = jdbc.query(
                "SELECT id, username, password_hash, display_name, role, org_id, enabled "
                        + "FROM sys_user WHERE id = ?",
                MAPPER, id);
        return rows.stream().findFirst();
    }
}
