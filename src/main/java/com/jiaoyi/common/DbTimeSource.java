package com.jiaoyi.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.jiaoyi.persistence.mapper.DbTimeMapper;

/**
 * 使用 MySQL 的 UTC_TIMESTAMP(3)，由同一个数据库为截止时间、开标和审计记录
 * 提供统一时间，不受 JVM 时钟设置影响。
 *
 * @Profile("!test") 是 Spring 的条件装配注解：表示当前激活的 profile
 * 中不包含 test 时，才把这个类注册为 Bean；如果激活了 test profile
 * （如测试配置 spring.profiles.active=test），DbTimeSource 就不会被创建
 */
@Component
@Profile("!test")
public class DbTimeSource implements TimeSource {

    private final DbTimeMapper timeMapper;

    public DbTimeSource(DbTimeMapper timeMapper) {
        this.timeMapper = timeMapper;
    }

    @Override
    public Instant now() {
        LocalDateTime utc = timeMapper.selectUtcNow();
        if (utc == null) {
            throw new IllegalStateException("数据库未返回当前 UTC 时间");
        }
        return utc.toInstant(ZoneOffset.UTC);
    }
}
