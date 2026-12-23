package com.jiaoyi.common;

import org.springframework.http.HttpStatus;

/**
 * 请求被限流时抛出的异常，携带建议重试秒数供响应头 Retry-After 使用。
 */
public class RateLimitExceededException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String action, long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                action + "过于频繁，请 " + Math.max(1L, retryAfterSeconds) + " 秒后重试");
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
