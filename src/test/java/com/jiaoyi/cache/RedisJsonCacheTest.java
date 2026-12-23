package com.jiaoyi.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Redis 缓存工具在连接故障时回退为空结果且不向外抛异常，保证业务可降级查数据库。
 */
class RedisJsonCacheTest {

    @Test
    void degradesGracefullyWhenRedisUnavailable() {
        StringRedisTemplate failing = new StringRedisTemplate() {
            @Override
            public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
                throw new RedisConnectionFailureException("模拟 Redis 故障");
            }

            @Override
            public org.springframework.data.redis.core.ValueOperations<String, String> opsForValue() {
                throw new RedisConnectionFailureException("模拟 Redis 故障");
            }

            @Override
            public Boolean delete(String key) {
                throw new RedisConnectionFailureException("模拟 Redis 故障");
            }
        };
        RedisJsonCache cache = new RedisJsonCache(failing, new ObjectMapper());

        assertThat(cache.get("missing", String.class)).isEqualTo(Optional.empty());
        cache.put("key", "value", Duration.ofSeconds(1));
        cache.evict("key");
    }
}
