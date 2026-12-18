package com.jiaoyi.bootstrap;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.jiaoyi.common.TimeSource;

/**
 * Local demonstration accounts, created only when app.demo.enabled=true and
 * only if they do not already exist. Passwords are documented in README and
 * are for local demo only; production must disable this initializer.
 */
@Component
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final TimeSource timeSource;

    public DemoDataInitializer(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, TimeSource timeSource) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.timeSource = timeSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        Instant now = timeSource.now();
        long buyerOrg = ensureOrg("示例采购单位", "PURCHASER", "DEMO-BUYER-0001", now);
        long supplierA = ensureOrg("甲供应商有限公司", "SUPPLIER", "DEMO-SUPPLIER-A", now);
        long supplierB = ensureOrg("乙供应商有限公司", "SUPPLIER", "DEMO-SUPPLIER-B", now);
        long supplierC = ensureOrg("丙供应商有限公司", "SUPPLIER", "DEMO-SUPPLIER-C", now);
        long supervisorOrg = ensureOrg("示例监管单位", "REGULATOR", "DEMO-SUPERVISOR-0001", now);

        int created = 0;
        created += ensureUser("buyer", "Buyer@12345", "采购人经办", "PURCHASER", buyerOrg, now);
        created += ensureUser("supplier_a", "Supplier@12345", "甲供应商经办", "SUPPLIER", supplierA, now);
        created += ensureUser("supplier_b", "Supplier@12345", "乙供应商经办", "SUPPLIER", supplierB, now);
        created += ensureUser("supplier_c", "Supplier@12345", "丙供应商经办", "SUPPLIER", supplierC, now);
        created += ensureUser("supervisor", "Supervisor@12345", "监管人员", "SUPERVISOR", supervisorOrg, now);
        log.info("演示数据初始化完成：新增 {} 个演示账号（详见 README；生产请设置 JIAOYI_DEMO_ENABLED=false）", created);
    }

    private long ensureOrg(String name, String type, String creditCode, Instant now) {
        var existing = jdbc.queryForList("SELECT id FROM organization WHERE credit_code = ?", Long.class, creditCode);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO organization (region_code, name, org_type, credit_code, enabled, created_at) "
                            + "VALUES ('DEMO-REGION', ?, ?, ?, 1, ?)",
                    new String[] {"id"});
            ps.setString(1, name);
            ps.setString(2, type);
            ps.setString(3, creditCode);
            ps.setObject(4, LocalDateTime.ofInstant(now, ZoneOffset.UTC));
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("演示组织创建失败");
        }
        return id.longValue();
    }

    private int ensureUser(String username, String rawPassword, String displayName, String role,
                           long orgId, Instant now) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username = ?", Integer.class, username);
        if (count != null && count > 0) {
            return 0;
        }
        jdbc.update(
                "INSERT INTO sys_user (username, password_hash, display_name, role, org_id, enabled, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 1, ?)",
                username, passwordEncoder.encode(rawPassword), displayName, role, orgId,
                LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        return 1;
    }
}
