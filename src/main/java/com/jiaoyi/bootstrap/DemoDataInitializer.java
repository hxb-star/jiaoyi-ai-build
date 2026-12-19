package com.jiaoyi.bootstrap;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.jiaoyi.auth.Role;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.organization.Organization;
import com.jiaoyi.organization.OrganizationRepository;

/**
 * 本地演示账号：仅当 app.demo.enabled=true 且账号尚不存在时创建。
 * 密码记录在 README 中，仅供本地演示使用；生产环境必须禁用此初始化器。
 */
@Component
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final OrganizationRepository organizations;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TimeSource timeSource;

    public DemoDataInitializer(OrganizationRepository organizations, UserRepository users,
                               PasswordEncoder passwordEncoder, TimeSource timeSource) {
        this.organizations = organizations;
        this.users = users;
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
        long expertOrg = ensureOrg("示例评审专家库", "EXPERT", "DEMO-EXPERT-0001", now);

        int created = 0;
        created += ensureUser("buyer", "Buyer@12345", "采购人经办", "PURCHASER", buyerOrg, now);
        created += ensureUser("supplier_a", "Supplier@12345", "甲供应商经办", "SUPPLIER", supplierA, now);
        created += ensureUser("supplier_b", "Supplier@12345", "乙供应商经办", "SUPPLIER", supplierB, now);
        created += ensureUser("supplier_c", "Supplier@12345", "丙供应商经办", "SUPPLIER", supplierC, now);
        created += ensureUser("supervisor", "Supervisor@12345", "监管人员", "SUPERVISOR", supervisorOrg, now);
        created += ensureUser("expert1", "Expert@12345", "评分专家一", "EXPERT", expertOrg, now);
        created += ensureUser("expert2", "Expert@12345", "评分专家二", "EXPERT", expertOrg, now);
        created += ensureUser("expert3", "Expert@12345", "评分专家三", "EXPERT", expertOrg, now);
        created += ensureUser("expert_reviewer", "Expert@12345", "复核专家", "EXPERT", expertOrg, now);
        log.info("演示数据初始化完成：新增 {} 个演示账号（详见 README；生产请设置 JIAOYI_DEMO_ENABLED=false）", created);
    }

    private long ensureOrg(String name, String type, String creditCode, Instant now) {
        return organizations.findByCreditCode(creditCode)
                .map(Organization::id)
                .orElseGet(() -> organizations.insert("DEMO-REGION", name, type, creditCode, true, now));
    }

    private int ensureUser(String username, String rawPassword, String displayName, String role,
                           long orgId, Instant now) {
        if (users.findByUsername(username).isPresent()) {
            return 0;
        }
        users.insert(username, passwordEncoder.encode(rawPassword), displayName, Role.valueOf(role), orgId,
                true, now);
        return 1;
    }
}
