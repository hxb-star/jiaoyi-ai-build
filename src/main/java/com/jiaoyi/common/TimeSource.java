package com.jiaoyi.common;

import java.time.Instant;

/**
 * 权威业务时钟。生产环境使用数据库时钟（UTC）；
 * 测试中用可调时钟替换。
 */
public interface TimeSource {

    Instant now();
}
