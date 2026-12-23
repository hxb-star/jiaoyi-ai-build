package com.jiaoyi.ratelimit;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * 基于 Redis ZSET + Lua 的滑动窗口限流器：一次脚本调用内完成过期清理、计数与写入，
 * 多实例共享同一限额；Redis 不可用时按约定 fail-open 放行并记录告警。
 */
@Component
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    private static final RedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local windowMillis = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]
            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - windowMillis)
            local count = redis.call('ZCARD', key)
            if count >= limit then
              local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
              local retry = windowMillis
              if oldest[2] then
                retry = tonumber(oldest[2]) + windowMillis - now
                if retry < 1 then retry = 1 end
              end
              return math.floor(retry)
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, windowMillis)
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public RedisRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Decision tryAcquire(String key, int limit, Duration window) {
        if (limit <= 0) {
            return Decision.allow();
        }
        long nowMillis = System.currentTimeMillis();
        long windowMillis = window.toMillis();
        try {
            Long retryMillis = redisTemplate.execute(SLIDING_WINDOW_SCRIPT, List.of(key),
                    Long.toString(nowMillis), Long.toString(windowMillis), Integer.toString(limit),
                    UUID.randomUUID().toString());
            if (retryMillis == null || retryMillis <= 0) {
                return Decision.allow();
            }
            long retryAfterSeconds = Math.max(1L, (retryMillis + 999) / 1000);
            return new Decision(false, retryAfterSeconds);
        } catch (RuntimeException e) {
            // Redis 故障不阻断投标/上传主流程：放行本次请求，由数据库行锁、POST 策略与清理任务兜底。
            log.warn("Redis 限流不可用，本次放行: key={}, reason={}", key, e.getMessage());
            return Decision.allow();
        }
    }
}
