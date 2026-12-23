package com.jiaoyi.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.jiaoyi.auth.Role;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.support.EmbeddedRedisSupport;
import com.jiaoyi.support.TestClockConfig;

@SpringBootTest(properties = "app.demo.enabled=true")
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class DemoDataInitializerIntegrationTest {

    @Autowired DemoDataInitializer initializer;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redisTemplate;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", EmbeddedRedisSupport::port);
        registry.add("spring.data.redis.timeout", () -> "500ms");
        registry.add("spring.data.redis.connect-timeout", () -> "500ms");
    }

    @Test
    void initializesDemoAccountsIdempotently() {
        // 清空其他测试留下的数据，确保真正走“首次创建”分支而不是命中已有账号。
        for (String table : List.of("finance_callback", "reconciliation_batch", "finance_order", "finance_bond",
                "expert_score", "expert_review", "announcement", "objection_case", "lot_extension",
                "archive_record", "evaluation_result", "bid_opening", "bid_revision", "bid",
                "tender_lot", "tender_project", "sys_user", "organization", "audit_log")) {
            jdbc.execute("DELETE FROM " + table);
        }
        EmbeddedRedisSupport.flush(redisTemplate);
        assertThat(users.findByUsername("buyer")).isEmpty();
        assertThat(organizations.findByCreditCode("DEMO-BUYER-0001")).isEmpty();

        initializer.run(null);

        for (String username : new String[] {"buyer", "supplier_a", "supplier_b", "supplier_c", "supervisor",
                "expert1", "expert2", "expert3", "expert_reviewer"}) {
            assertThat(users.findByUsername(username)).isPresent();
        }
        for (String creditCode : new String[] {"DEMO-BUYER-0001", "DEMO-SUPPLIER-A", "DEMO-SUPPLIER-B",
                "DEMO-SUPPLIER-C", "DEMO-SUPERVISOR-0001", "DEMO-EXPERT-0001"}) {
            assertThat(organizations.findByCreditCode(creditCode)).isPresent();
        }
        assertThat(count("sys_user")).isEqualTo(9);
        assertThat(count("organization")).isEqualTo(6);
        UserAccount buyer = users.findByUsername("buyer").orElseThrow();
        assertThat(buyer.role()).isEqualTo(Role.PURCHASER);
        assertThat(users.findByUsername("expert1").orElseThrow().role()).isEqualTo(Role.EXPERT);
        assertThat(users.findByUsername("expert_reviewer").orElseThrow().role()).isEqualTo(Role.EXPERT);
        assertThat(passwordEncoder.matches("Buyer@12345", buyer.passwordHash())).isTrue();

        initializer.run(null);

        assertThat(count("sys_user")).isEqualTo(9);
        assertThat(count("organization")).isEqualTo(6);
    }

    private long count(String table) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }
}
