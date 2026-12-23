package com.jiaoyi.supervision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.finance.FinanceSignature;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.support.IntegrationTestBase;

/** 监管查询、总览、CSV 安全导出与归档快照扩展验收。 */
class SupervisionIntegrationTest extends IntegrationTestBase {

    private static final String SECRET = "local-demo-finance-secret";

    @Autowired LifecycleWorker worker;

    @Test
    void summaryFilterPaginationAndRoleGateWork() throws Exception {
        long publishedId = createPublishedWithBond("公开过滤项目", 50000);
        activateBondFor(publishedId, "supplier_a", 50000);
        createDraft("监管草稿项目");

        getAs("/api/supervision/summary", "buyer").andExpect(status().isForbidden());
        getAs("/api/supervision/lots", "buyer").andExpect(status().isForbidden());
        mvc.perform(get("/api/supervision/summary")).andExpect(status().isUnauthorized());

        JsonNode summary = json(getAs("/api/supervision/summary", "supervisor").andExpect(status().isOk()));
        assertThat(summary.path("totalLots").asInt()).isEqualTo(2);
        assertThat(summary.path("lotsByStatus").path("PUBLISHED").asInt()).isEqualTo(1);
        assertThat(summary.path("lotsByStatus").path("DRAFT").asInt()).isEqualTo(1);
        assertThat(summary.path("activeBonds").asInt()).isEqualTo(1);
        assertThat(summary.path("activeBondAmountCents").asLong()).isEqualTo(50000);
        assertThat(summary.path("blockingCases").asInt()).isZero();

        JsonNode page = json(getAs(
                "/api/supervision/lots?status=PUBLISHED&keyword=过滤&from=" + T0.minusSeconds(1)
                        + "&to=" + T0.plusSeconds(1) + "&page=0&size=1", "supervisor")
                .andExpect(status().isOk()));
        assertThat(page.path("total").asLong()).isEqualTo(1);
        assertThat(page.path("page").asInt()).isZero();
        assertThat(page.path("size").asInt()).isEqualTo(1);
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.path("items").get(0).path("lotId").asLong()).isEqualTo(publishedId);
        assertThat(page.path("items").get(0).path("bidBondCents").asLong()).isEqualTo(50000);
        assertThat(page.path("items").get(0).path("activeBondCount").asInt()).isEqualTo(1);

        JsonNode draftOnly = json(getAs("/api/supervision/lots?status=DRAFT", "supervisor")
                .andExpect(status().isOk()));
        assertThat(draftOnly.path("total").asLong()).isEqualTo(1);
        assertThat(draftOnly.path("items").get(0).path("status").asText()).isEqualTo("DRAFT");

        JsonNode none = json(getAs("/api/supervision/lots?keyword=不存在", "supervisor")
                .andExpect(status().isOk()));
        assertThat(none.path("total").asLong()).isZero();
        JsonNode capped = json(getAs("/api/supervision/lots?size=500", "supervisor")
                .andExpect(status().isOk()));
        assertThat(capped.path("size").asInt()).isEqualTo(100);

        getAs("/api/supervision/lots?status=UNKNOWN", "supervisor").andExpect(status().isBadRequest());
    }

    @Test
    void exportsCsvWithBomEscapingFormulaInjectionAndAuditRows() throws Exception {
        String formulaName = "=SUM(1,1),\"x\"";
        createDraft(formulaName);

        getAs("/api/supervision/lots/export.csv", "buyer").andExpect(status().isForbidden());
        getAs("/api/supervision/audit/export.csv", "buyer").andExpect(status().isForbidden());
        mvc.perform(get("/api/supervision/lots/export.csv")).andExpect(status().isUnauthorized());

        MvcResult lotExport = getAs("/api/supervision/lots/export.csv?keyword=SUM", "supervisor")
                .andExpect(status().isOk()).andReturn();
        assertThat(lotExport.getResponse().getContentType()).contains("text/csv");
        assertThat(lotExport.getResponse().getHeader("Content-Disposition")).contains("attachment");
        String lotCsv = lotExport.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(lotCsv).startsWith("\uFEFF");
        assertThat(lotCsv).contains("项目编号,项目名称,标段,采购人,状态");
        assertThat(lotCsv).contains("\"'=SUM(1,1),\"\"x\"\"\"");

        MvcResult auditExport = getAs("/api/supervision/audit/export.csv", "supervisor")
                .andExpect(status().isOk()).andReturn();
        String auditCsv = auditExport.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(auditCsv).startsWith("\uFEFF");
        assertThat(auditCsv).contains("seq,occurred_at,actor_username,action");
        assertThat(auditCsv).contains("PROJECT_CREATED");
    }

    @Test
    void archiveSnapshotVersionThreeContainsAttachmentsAndStableHash() throws Exception {
        long lotId = json(mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                draft("归档快照项目", 1000000, T0.plusSeconds(3600), 60))))
                .andExpect(status().isCreated())).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        jdbc.update("""
                INSERT INTO attachment (lot_id, kind, owner_org_id, uploaded_by, original_name, content_type,
                    size_bytes, sha256, object_key, status, created_at, completed_at)
                VALUES (?, 'TENDER', ?, ?, '归档招标文件.pdf', 'application/pdf', 3, ?, ?, 'READY', ?, ?)
                """, lotId, buyerOrgId, buyerId, Hashes.sha256Hex("abc"),
                "attachments/tender/fixture-archive", LocalDateTime.ofInstant(T0, ZoneOffset.UTC),
                LocalDateTime.ofInstant(T0, ZoneOffset.UTC));
        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();
        JsonNode archived = json(postAs("/api/lots/" + lotId + "/archive", "buyer")
                .andExpect(status().isOk()));
        String snapshotJson = jdbc.queryForObject(
                "SELECT snapshot_json FROM archive_record WHERE lot_id = ?", String.class, lotId);
        JsonNode snapshot = objectMapper.readTree(snapshotJson);
        assertThat(snapshot.path("schemaVersion").asText()).isEqualTo("3");
        for (String field : new String[] {"announcements", "financeBonds", "financeOrders",
                "objectionCases", "expertReviews", "expertScores", "attachments"}) {
            assertThat(snapshot.path(field).isArray()).as("快照应包含数组字段 %s", field).isTrue();
        }
        assertThat(snapshot.path("attachments")).hasSize(1);
        JsonNode attachment = snapshot.path("attachments").get(0);
        assertThat(attachment.path("originalName").asText()).isEqualTo("归档招标文件.pdf");
        assertThat(attachment.has("fileKey")).isFalse();
        assertThat(attachment.has("fileIv")).isFalse();
        assertThat(attachment.has("objectKey")).isFalse();
        assertThat(Hashes.sha256Hex(snapshotJson))
                .isEqualTo(archived.path("archive").path("snapshotSha256").asText());
    }

    private long createDraft(String name) throws Exception {
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                draft(name, 1000000, T0.plusSeconds(3600), 60))))
                .andExpect(status().isCreated());
        return json(created).path("lot").path("id").asLong();
    }

    private long createPublishedWithBond(String name, long bondCents) throws Exception {
        Map<String, Object> body = draft(name, 1000000, T0.plusSeconds(3600), 60);
        body.put("bidBondCents", bondCents);
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
        long lotId = json(created).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        return lotId;
    }

    private void activateBondFor(long lotId, String username, long amountCents) throws Exception {
        ResultActions applied = postJson("/api/lots/" + lotId + "/bonds",
                Map.of("bondType", "CASH"), username);
        applied.andExpect(status().isCreated());
        String orderNo = json(applied).path("orders").get(0).path("orderNo").asText();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", "ORDER_SUCCEEDED");
        payload.put("orderNo", orderNo);
        payload.put("amountCents", amountCents);
        payload.put("externalTradeNo", "EXT-SUP-" + lotId);
        payload.put("occurredAt", T0.toString());
        String rawBody = objectMapper.writeValueAsString(payload);
        long timestamp = T0.getEpochSecond();
        String eventId = "evt-sup-" + lotId;
        String signature = FinanceSignature.sign(SECRET, Long.toString(timestamp), "PAY", eventId, rawBody);
        mvc.perform(post("/api/finance/callbacks/PAY")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Finance-Event-Id", eventId)
                        .header("X-Finance-Timestamp", Long.toString(timestamp))
                        .header("X-Finance-Signature", signature).content(rawBody))
                .andExpect(status().isOk());
    }
}
