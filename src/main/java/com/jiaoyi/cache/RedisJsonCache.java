package com.jiaoyi.cache;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Redis JSON 缓存读写工具：Redis 或序列化异常时回退为空结果并记录告警，
 * 调用方继续从数据库读取，不让缓存故障影响业务可用性。
 */
@Component
public class RedisJsonCache {

    private static final Logger log = LoggerFactory.getLogger(RedisJsonCache.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisJsonCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /** 读取并反序列化缓存值；不存在或异常时返回空。 */
    public <T> Optional<T> get(String key, Class<T> type) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, type));
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("读取 Redis 缓存失败，回退数据库: key={}, reason={}", key, e.getMessage());
            return Optional.empty();
        }
    }

    /** 写入带过期时间的缓存值；失败时忽略本次缓存。 */
    public void put(String key, Object value, Duration ttl) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("写入 Redis 缓存失败，忽略本次缓存: key={}, reason={}", key, e.getMessage());
        }
    }

    /** 删除单个缓存键；失败时忽略，由 TTL 兜底过期。 */
    public void evict(String key) {
        try {
            redisTemplate.delete(key);
        } catch (RuntimeException e) {
            log.warn("删除 Redis 缓存失败，等待 TTL 过期: key={}, reason={}", key, e.getMessage());
        }
    }
}
