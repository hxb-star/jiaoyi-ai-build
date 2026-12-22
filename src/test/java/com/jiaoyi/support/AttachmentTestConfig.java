package com.jiaoyi.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 附件测试配置：用内存替身覆盖真实 MinIO 存储实现。
 */
@TestConfiguration(proxyBeanMethods = false)
public class AttachmentTestConfig {

    /** 为主测试上下文提供优先使用的内存存储替身。 */
    @Bean
    @Primary
    public InMemoryAttachmentStorage inMemoryAttachmentStorage() {
        return new InMemoryAttachmentStorage();
    }
}
