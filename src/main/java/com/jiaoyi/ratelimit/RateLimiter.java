package com.jiaoyi.ratelimit;

import java.time.Duration;

/**
 * 限流器端口：在指定时间窗口内按 key 限制调用次数。
 */
public interface RateLimiter {

    /**
     * 尝试消费一次配额。
     *
     * @param key 限流键（通常包含接口名与用户/组织标识）
     * @param limit 窗口内允许的最大次数；小于等于 0 表示不限制
     * @param window 滑动窗口时长
     * @return 是否放行；拒绝时携带建议重试秒数
     */
    Decision tryAcquire(String key, int limit, Duration window);

    /**
     * 限流判定结果。
     *
     * @param allowed 是否放行
     * @param retryAfterSeconds 拒绝时建议等待的秒数；放行时为 0
     */
    record Decision(boolean allowed, long retryAfterSeconds) {

        /** 放行结果。 */
        public static Decision allow() {
            return new Decision(true, 0);
        }
    }
}
