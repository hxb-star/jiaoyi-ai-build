package com.jiaoyi.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.jiaoyi.support.IntegrationTestBase;

/**
 * Redis 滑动窗口限流器测试：覆盖额度内放行、超限拒绝、窗口过期恢复与 Redis 故障降级。
 */
class RedisRateLimiterTest extends IntegrationTestBase {

    @Autowired RateLimiter rateLimiter;

    @Test
    void allowsUpToLimitRejectsOverflowAndRecoversAfterWindow() throws Exception {
        String key = "test:ratelimit:" + UUID.randomUUID();
        Duration window = Duration.ofMillis(200);

        assertThat(rateLimiter.tryAcquire(key, 2, window).allowed()).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 2, window).allowed()).isTrue();

        RateLimiter.Decision rejected = rateLimiter.tryAcquire(key, 2, window);
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterSeconds()).isEqualTo(1);

        Thread.sleep(250);
        assertThat(rateLimiter.tryAcquire(key, 2, window).allowed()).isTrue();
    }

    @Test
    void isolatesLimitsByKey() {
        Duration window = Duration.ofSeconds(60);
        String first = "test:ratelimit:a:" + UUID.randomUUID();
        String second = "test:ratelimit:b:" + UUID.randomUUID();

        assertThat(rateLimiter.tryAcquire(first, 1, window).allowed()).isTrue();
        assertThat(rateLimiter.tryAcquire(first, 1, window).allowed()).isFalse();
        assertThat(rateLimiter.tryAcquire(second, 1, window).allowed()).isTrue();
    }

    @Test
    void failsOpenWhenRedisUnavailable() {
        StringRedisTemplate failing = new StringRedisTemplate() {
            @Override
            public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
                throw new RedisConnectionFailureException("模拟 Redis 故障");
            }
        };
        RedisRateLimiter degraded = new RedisRateLimiter(failing);

        RateLimiter.Decision decision = degraded.tryAcquire("test:down", 1, Duration.ofSeconds(60));

        assertThat(decision.allowed()).isTrue();
    }
}
