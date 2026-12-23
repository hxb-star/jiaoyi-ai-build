package com.jiaoyi.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * Redis 读缓存测试：验证组织名称与用户查询会命中缓存，并带有 TTL 过期时间。
 */
class RedisCacheIntegrationTest extends IntegrationTestBase {

    @Autowired OrganizationRepository organizations;
    @Autowired UserRepository users;

    @Test
    void organizationNameIsCachedAndFallsBackToDatabaseAfterEviction() {
        String key = "jiaoyi:cache:org:name:" + buyerOrgId;
        assertThat(organizations.nameOf(buyerOrgId)).isEqualTo("示例采购单位");
        assertThat(redisTemplate.opsForValue().get(key)).isEqualTo("\"示例采购单位\"");
        assertThat(redisTemplate.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 1800L);

        // 直接改库后仍返回缓存值，证明读走的是缓存而不是每次都查 MySQL。
        jdbc.update("UPDATE organization SET name = ? WHERE id = ?", "改名后的采购单位", buyerOrgId);
        assertThat(organizations.nameOf(buyerOrgId)).isEqualTo("示例采购单位");

        redisTemplate.delete(key);
        assertThat(organizations.nameOf(buyerOrgId)).isEqualTo("改名后的采购单位");
    }

    @Test
    void userByUsernameIsCachedWithTtl() {
        String key = "jiaoyi:cache:user:username:buyer";
        UserAccount first = users.findByUsername("buyer").orElseThrow();
        assertThat(first.username()).isEqualTo("buyer");
        String cached = redisTemplate.opsForValue().get(key);
        assertThat(cached).contains("\"username\":\"buyer\"").contains("\"role\":\"PURCHASER\"");
        assertThat(redisTemplate.getExpire(key, TimeUnit.SECONDS)).isBetween(1L, 30L);

        jdbc.update("UPDATE sys_user SET display_name = ? WHERE username = ?", "改名后的采购人", "buyer");
        assertThat(users.findByUsername("buyer").orElseThrow().displayName()).isEqualTo("采购人经办");

        redisTemplate.delete(key);
        assertThat(users.findByUsername("buyer").orElseThrow().displayName()).isEqualTo("改名后的采购人");
    }
}
