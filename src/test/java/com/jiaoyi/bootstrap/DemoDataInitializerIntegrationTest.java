package com.jiaoyi.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import com.jiaoyi.auth.Role;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.organization.OrganizationRepository;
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

    @Test
    void initializesDemoAccountsIdempotently() {
        // 清空其他测试留下的数据，确保真正走“首次创建”分支而不是命中已有账号。
        for (String table : List.of("archive_record", "evaluation_result", "bid_opening", "bid_revision", "bid",
                "tender_lot", "tender_project", "sys_user", "organization", "audit_log")) {
            jdbc.execute("DELETE FROM " + table);
        }
        assertThat(users.findByUsername("buyer")).isEmpty();
        assertThat(organizations.findByCreditCode("DEMO-BUYER-0001")).isEmpty();

        initializer.run(null);

        for (String username : new String[] {"buyer", "supplier_a", "supplier_b", "supplier_c", "supervisor"}) {
            assertThat(users.findByUsername(username)).isPresent();
        }
        for (String creditCode : new String[] {"DEMO-BUYER-0001", "DEMO-SUPPLIER-A", "DEMO-SUPPLIER-B",
                "DEMO-SUPPLIER-C", "DEMO-SUPERVISOR-0001"}) {
            assertThat(organizations.findByCreditCode(creditCode)).isPresent();
        }
        assertThat(count("sys_user")).isEqualTo(5);
        assertThat(count("organization")).isEqualTo(5);
        UserAccount buyer = users.findByUsername("buyer").orElseThrow();
        assertThat(buyer.role()).isEqualTo(Role.PURCHASER);
        assertThat(passwordEncoder.matches("Buyer@12345", buyer.passwordHash())).isTrue();

        initializer.run(null);

        assertThat(count("sys_user")).isEqualTo(5);
        assertThat(count("organization")).isEqualTo(5);
    }

    private long count(String table) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }
}
