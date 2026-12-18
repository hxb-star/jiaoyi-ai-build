package com.jiaoyi.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Uses MySQL UTC_TIMESTAMP(3) so a single database defines time for deadlines,
 * opening and audit entries, independent of JVM clock settings.
 */
@Component
@Profile("!test")
public class DbTimeSource implements TimeSource {

    private final JdbcTemplate jdbc;

    public DbTimeSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Instant now() {
        LocalDateTime utc = jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)", LocalDateTime.class);
        if (utc == null) {
            throw new IllegalStateException("数据库未返回当前 UTC 时间");
        }
        return utc.toInstant(ZoneOffset.UTC);
    }
}
