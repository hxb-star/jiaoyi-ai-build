package com.jiaoyi.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.bid.SealCodec;
import com.jiaoyi.bid.SealedEnvelope;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "Test@12345";
    protected static final Instant T0 = Instant.parse("2026-01-10T08:00:00Z");

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MutableClock clock;
    @Autowired protected StringRedisTemplate redisTemplate;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected PasswordEncoder passwordEncoder;
    @Autowired protected SealCodec sealCodec;
    @Autowired protected UserRepository userRepository;

    protected long buyerOrgId;
    protected long supplierAOrgId;
    protected long supplierBOrgId;
    protected long supplierCOrgId;
    protected long supervisorOrgId;
    protected long buyerId;
    protected long supplierAId;
    protected long supplierBId;
    protected long supplierCId;
    protected long supervisorId;
    protected long expertOrgId;
    protected long expert1Id;
    protected long expert2Id;
    protected long expert3Id;
    protected long reviewerId;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", EmbeddedRedisSupport::port);
        registry.add("spring.data.redis.timeout", () -> "500ms");
        registry.add("spring.data.redis.connect-timeout", () -> "500ms");
    }

    @BeforeEach
    protected void resetState() {
        clock.set(T0);
        for (String table : List.of("attachment", "finance_callback", "reconciliation_batch", "finance_order", "finance_bond",
                "expert_score", "expert_review", "announcement", "objection_case", "lot_extension",
                "archive_record", "evaluation_result", "bid_opening", "bid_revision", "bid",
                "tender_lot", "tender_project", "sys_user", "organization", "audit_log")) {
            jdbc.execute("DELETE FROM " + table);
        }
        jdbc.update("UPDATE audit_chain SET last_seq = 0, last_hash = ? WHERE id = 1", "0".repeat(64));
        EmbeddedRedisSupport.flush(redisTemplate);

        buyerOrgId = insertOrg("示例采购单位", "PURCHASER", "TEST-BUYER");
        supplierAOrgId = insertOrg("甲供应商有限公司", "SUPPLIER", "TEST-SUPPLIER-A");
        supplierBOrgId = insertOrg("乙供应商有限公司", "SUPPLIER", "TEST-SUPPLIER-B");
        supplierCOrgId = insertOrg("丙供应商有限公司", "SUPPLIER", "TEST-SUPPLIER-C");
        supervisorOrgId = insertOrg("示例监管单位", "REGULATOR", "TEST-SUPERVISOR");
        expertOrgId = insertOrg("示例评审专家库", "EXPERT", "TEST-EXPERT");

        String hash = passwordEncoder.encode(PASSWORD);
        buyerId = insertUser("buyer", hash, "采购人经办", "PURCHASER", buyerOrgId);
        supplierAId = insertUser("supplier_a", hash, "甲供应商经办", "SUPPLIER", supplierAOrgId);
        supplierBId = insertUser("supplier_b", hash, "乙供应商经办", "SUPPLIER", supplierBOrgId);
        supplierCId = insertUser("supplier_c", hash, "丙供应商经办", "SUPPLIER", supplierCOrgId);
        supervisorId = insertUser("supervisor", hash, "监管人员", "SUPERVISOR", supervisorOrgId);
        expert1Id = insertUser("expert1", hash, "评分专家一", "EXPERT", expertOrgId);
        expert2Id = insertUser("expert2", hash, "评分专家二", "EXPERT", expertOrgId);
        expert3Id = insertUser("expert3", hash, "评分专家三", "EXPERT", expertOrgId);
        reviewerId = insertUser("expert_reviewer", hash, "复核专家", "EXPERT", expertOrgId);
    }

    protected long createPublishedLot(String name, long ceilingCents, Instant deadline, long publicitySeconds)
            throws Exception {
        Map<String, Object> draft = draft(name, ceilingCents, deadline, publicitySeconds);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated());
        long lotId = json(created).path("lot").path("id").asLong();
        mvc.perform(post("/api/lots/" + lotId + "/publish").with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isOk());
        return lotId;
    }

    protected Map<String, Object> draft(String name, long ceilingCents, Instant deadline, long publicitySeconds) {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("name", name);
        draft.put("description", "第一阶段端到端测试采购项目");
        draft.put("maxPriceCents", ceilingCents);
        draft.put("bidDeadline", deadline.toString());
        draft.put("publicitySeconds", publicitySeconds);
        return draft;
    }

    protected JsonNode detail(String username, long lotId) throws Exception {
        ResultActions result = mvc.perform(get("/api/lots/" + lotId).with(httpBasic(username, PASSWORD)))
                .andExpect(status().isOk());
        return json(result);
    }

    protected SealedEnvelope envelopeFor(long priceCents) throws Exception {
        return envelopeFor(priceCents, 15, "密封报价文件，开标前不得泄露", null);
    }

    protected SealedEnvelope envelopeFor(long priceCents, Integer deliveryDays, String remark, String extraJson)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("priceCents", priceCents);
        if (deliveryDays != null) {
            payload.put("deliveryDays", deliveryDays);
        }
        payload.put("remark", remark);
        return sealCodec.encryptForClient(objectMapper.writeValueAsBytes(payload));
    }

    protected ResultActions submitEnvelope(String username, long lotId, String idempotencyKey,
                                           SealedEnvelope envelope) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("keyId", envelope.keyId());
        body.put("wrappedKey", envelope.wrappedKey());
        body.put("iv", envelope.iv());
        body.put("ciphertext", envelope.ciphertext());
        return mvc.perform(post("/api/lots/" + lotId + "/bids").with(httpBasic(username, PASSWORD))
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    protected ResultActions postJson(String url, Object body, String username) throws Exception {
        return mvc.perform(post(url).with(httpBasic(username, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    protected ResultActions putJson(String url, Object body, String username) throws Exception {
        return mvc.perform(put(url).with(httpBasic(username, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    protected ResultActions postAs(String url, String username) throws Exception {
        return mvc.perform(post(url).with(httpBasic(username, PASSWORD)));
    }

    protected ResultActions getAs(String url, String username) throws Exception {
        return mvc.perform(get(url).with(httpBasic(username, PASSWORD)));
    }

    protected JsonNode json(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected CurrentUser currentUser(String username) {
        UserAccount account = userRepository.findByUsername(username).orElseThrow();
        return new CurrentUser(account.id(), account.username(), account.displayName(),
                account.role(), account.orgId());
    }

    protected int auditCount(String action) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = ?", Integer.class, action);
        return count == null ? 0 : count;
    }

    private long insertOrg(String name, String type, String creditCode) {
        jdbc.update("INSERT INTO organization (region_code, name, org_type, credit_code, enabled, created_at) "
                        + "VALUES ('TEST-REGION', ?, ?, ?, 1, ?)",
                name, type, creditCode, LocalDateTime.ofInstant(T0, ZoneOffset.UTC));
        Long id = jdbc.queryForObject("SELECT id FROM organization WHERE credit_code = ?", Long.class, creditCode);
        if (id == null) {
            throw new IllegalStateException("测试组织插入失败");
        }
        return id;
    }

    private long insertUser(String username, String hash, String displayName, String role, long orgId) {
        jdbc.update("INSERT INTO sys_user "
                        + "(username, password_hash, display_name, role, org_id, enabled, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 1, ?)",
                username, hash, displayName, role, orgId, LocalDateTime.ofInstant(T0, ZoneOffset.UTC));
        Long id = jdbc.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, username);
        if (id == null) {
            throw new IllegalStateException("测试用户插入失败");
        }
        return id;
    }
}
