package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;

/**
 * 投标密封载荷附件描述、开标校验、下载授权和归档快照的集成测试。
 */
class BidAttachmentOpeningIntegrationTest extends AttachmentIntegrationTestBase {

    private static final Instant DEADLINE = T0.plus(Duration.ofMinutes(10));
    private static final byte[] FILE_KEY = filled(32, (byte) 7);
    private static final byte[] FILE_IV = filled(12, (byte) 3);
    private static final String KEY_B64 = Base64.getEncoder().encodeToString(FILE_KEY);
    private static final String IV_B64 = Base64.getEncoder().encodeToString(FILE_IV);
    private static final String BID_NAME = "投标文件.pdf";
    private static final String PDF_TYPE = "application/pdf";

    @Autowired
    OpeningService openingService;

    @Test
    void openingMarksBoundAttachmentOpenedAndStoresFileKey() throws Exception {
        long lotId = createPublishedLot("投标附件开标测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId, "supplier_a");
        submitWithAttachment("supplier_a", lotId, "opening-attach-1",
                envelopeWithAttachment(attachmentId, 800_000), attachmentId).andExpect(status().isOk());

        clock.set(DEADLINE);
        OpeningSummary summary = openingService.openLot(lotId);
        assertThat(summary.status()).isEqualTo("OPENED");
        assertThat(summary.decrypted()).isEqualTo(1);
        assertThat(summary.invalid()).isZero();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, file_key, file_iv, opened_at FROM attachment WHERE id = ?", attachmentId);
        assertThat(row.get("status")).isEqualTo("OPENED");
        assertThat(row.get("file_key")).isEqualTo(KEY_B64);
        assertThat(row.get("file_iv")).isEqualTo(IV_B64);
        assertThat(row.get("opened_at")).isNotNull();
        String outcome = jdbc.queryForObject(
                "SELECT outcome FROM bid_opening WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierAOrgId);
        assertThat(outcome).isEqualTo("DECRYPTED");
        assertThat(auditCount("BID_ATTACHMENT_OPENED")).isEqualTo(1);
        String details = jdbc.queryForObject(
                "SELECT details_json FROM audit_log WHERE action = 'BID_ATTACHMENT_OPENED'", String.class);
        assertThat(details).contains("\"attachmentId\":" + attachmentId)
                .doesNotContain(KEY_B64).doesNotContain(IV_B64);
    }

    @Test
    void openingRejectsAttachmentMismatchAndReleasesNothing() throws Exception {
        long lotId = createPublishedLot("投标附件不匹配测试", 1_000_000L, DEADLINE, 3600);
        long attachmentA = createReadyBidAttachment(lotId, "supplier_a");
        long attachmentB = createReadyBidAttachment(lotId, "supplier_b");
        long attachmentC = createReadyBidAttachment(lotId, "supplier_c");
        long orphanLotId = createPublishedLot("无绑定附件测试", 1_000_000L, DEADLINE, 3600);
        submitWithAttachment("supplier_a", lotId, "opening-mismatch-1",
                envelopeWithAttachment(attachmentA + 1_000, 800_000), attachmentA).andExpect(status().isOk());
        submitWithAttachment("supplier_b", lotId, "opening-mismatch-2",
                envelopeFor(810_000), attachmentB).andExpect(status().isOk());
        submitWithAttachment("supplier_c", lotId, "opening-valid-control",
                envelopeWithAttachment(attachmentC, 820_000), attachmentC).andExpect(status().isOk());
        submitWithAttachment("supplier_a", orphanLotId, "opening-orphan-attachment",
                envelopeWithAttachment(999_999L, 800_000), null).andExpect(status().isOk());

        clock.set(DEADLINE);
        OpeningSummary summary = openingService.openLot(lotId);
        assertThat(summary.decrypted()).isEqualTo(1);
        assertThat(summary.invalid()).isEqualTo(2);
        assertThat(outcomeFor(lotId, supplierAOrgId)).isEqualTo("INVALID");
        assertThat(outcomeFor(lotId, supplierBOrgId)).isEqualTo("INVALID");
        assertThat(outcomeFor(lotId, supplierCOrgId)).isEqualTo("DECRYPTED");
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentA))
                .isEqualTo("BOUND");
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentB))
                .isEqualTo("BOUND");
        assertThat(jdbc.queryForObject("SELECT file_key FROM attachment WHERE id = ?", String.class, attachmentA))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT file_key FROM attachment WHERE id = ?", String.class, attachmentB))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentC))
                .isEqualTo("OPENED");

        OpeningSummary orphanSummary = openingService.openLot(orphanLotId);
        assertThat(orphanSummary.decrypted()).isZero();
        assertThat(orphanSummary.invalid()).isEqualTo(1);
        assertThat(outcomeFor(orphanLotId, supplierAOrgId)).isEqualTo("INVALID");
        assertThat(auditCount("BID_ATTACHMENT_OPENED")).isEqualTo(1);
    }

    @Test
    void downloadDescriptorBeforeOpeningIsRejected() throws Exception {
        long lotId = createPublishedLot("开标前不可下载附件测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId, "supplier_a");
        submitWithAttachment("supplier_a", lotId, "before-opening-download",
                envelopeWithAttachment(attachmentId, 800_000), attachmentId).andExpect(status().isOk());

        MvcResult result = getAs("/api/attachments/" + attachmentId + "/download", "buyer")
                .andExpect(status().isConflict()).andReturn();
        assertThat(result.getResponse().getContentAsString(UTF_8)).doesNotContain(KEY_B64).doesNotContain(IV_B64);
        JsonNode list = json(getAs("/api/lots/" + lotId + "/attachments", "buyer").andExpect(status().isOk()));
        assertThat(list.path("bidAttachments")).isEmpty();
        assertThat(list.toString()).doesNotContain("fileKey").doesNotContain("fileIv").doesNotContain("objectKey");
        JsonNode supplierList = json(getAs("/api/lots/" + lotId + "/attachments", "supplier_a")
                .andExpect(status().isOk()));
        assertThat(supplierList.path("bidAttachments")).isEmpty();
        assertThat(supplierList.path("myBidAttachment").path("originalName").asText()).isEqualTo(BID_NAME);
    }

    @Test
    void listNeverLeaksKeysOrObjectKeys() throws Exception {
        long lotId = createPublishedLot("附件列表脱敏测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId, "supplier_a");
        assignExpertPanel(lotId);
        submitWithAttachment("supplier_a", lotId, "list-leak-before",
                envelopeWithAttachment(attachmentId, 800_000), attachmentId).andExpect(status().isOk());

        for (String username : new String[] {"buyer", "supervisor", "supplier_a", "supplier_b", "expert1"}) {
            JsonNode json = json(getAs("/api/lots/" + lotId + "/attachments", username).andExpect(status().isOk()));
            assertThat(json.toString()).doesNotContain("fileKey").doesNotContain("fileIv").doesNotContain("objectKey");
        }
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "buyer").andExpect(status().isOk()))
                .path("bidAttachments")).isEmpty();
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "supplier_a").andExpect(status().isOk()))
                .path("bidAttachments")).isEmpty();

        clock.set(DEADLINE);
        openingService.openLot(lotId);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "buyer").andExpect(status().isOk()))
                .path("bidAttachments")).hasSize(1);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "supervisor").andExpect(status().isOk()))
                .path("bidAttachments")).hasSize(1);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "expert1").andExpect(status().isOk()))
                .path("bidAttachments")).hasSize(1);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "expert_reviewer").andExpect(status().isOk()))
                .path("bidAttachments")).hasSize(1);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "supplier_a").andExpect(status().isOk()))
                .path("bidAttachments")).hasSize(1);
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "supplier_b").andExpect(status().isOk()))
                .path("bidAttachments")).isEmpty();
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "expert2").andExpect(status().isOk()))
                .path("bidAttachments")).isEmpty();
        for (String username : new String[] {"buyer", "supervisor", "expert1", "supplier_a"}) {
            JsonNode json = json(getAs("/api/lots/" + lotId + "/attachments", username).andExpect(status().isOk()));
            assertThat(json.toString()).doesNotContain("fileKey").doesNotContain("fileIv").doesNotContain("objectKey");
        }
    }

    @Test
    void bidDownloadAllowedOnlyForAuthorizedRolesAfterOpening() throws Exception {
        long lotId = createPublishedLot("附件下载授权测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId, "supplier_a");
        assignExpertPanel(lotId);
        insertOtherBuyer();
        submitWithAttachment("supplier_a", lotId, "download-authorization",
                envelopeWithAttachment(attachmentId, 800_000), attachmentId).andExpect(status().isOk());
        clock.set(DEADLINE);
        openingService.openLot(lotId);

        for (String username : new String[] {"buyer", "supervisor", "expert1", "expert_reviewer", "supplier_a"}) {
            JsonNode download = json(getAs("/api/attachments/" + attachmentId + "/download", username)
                    .andExpect(status().isOk()));
            assertThat(download.path("encrypted").asBoolean()).as(username).isTrue();
            assertThat(download.path("fileKey").asText()).as(username).isEqualTo(KEY_B64);
            assertThat(download.path("iv").asText()).as(username).isEqualTo(IV_B64);
            assertThat(download.path("url").asText()).as(username).isNotBlank();
        }
        getAs("/api/attachments/" + attachmentId + "/download", "supplier_b").andExpect(status().isForbidden());
        getAs("/api/attachments/" + attachmentId + "/download", "expert2").andExpect(status().isForbidden());
        getAs("/api/attachments/" + attachmentId + "/download", "buyer2").andExpect(status().isForbidden());
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "supplier_b").andExpect(status().isOk()))
                .path("bidAttachments")).isEmpty();
        getAs("/api/lots/" + lotId + "/attachments", "buyer2").andExpect(status().isForbidden());
    }

    @Test
    void withdrawnRevisionAttachmentIsNeverOpened() throws Exception {
        long lotId = createPublishedLot("撤回版本附件测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId, "supplier_a");
        submitWithAttachment("supplier_a", lotId, "withdrawn-attach-1",
                envelopeWithAttachment(attachmentId, 800_000), attachmentId).andExpect(status().isOk());
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isOk());
        submitWithAttachment("supplier_a", lotId, "withdrawn-attach-2",
                envelopeFor(850_000), null).andExpect(status().isOk());

        clock.set(DEADLINE);
        OpeningSummary summary = openingService.openLot(lotId);
        assertThat(summary.decrypted()).isEqualTo(1);
        assertThat(summary.invalid()).isZero();
        assertThat(outcomeFor(lotId, supplierAOrgId)).isEqualTo("DECRYPTED");
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, file_key, file_iv FROM attachment WHERE id = ?", attachmentId);
        assertThat(row.get("status")).isEqualTo("BOUND");
        assertThat(row.get("file_key")).isNull();
        assertThat(row.get("file_iv")).isNull();
        getAs("/api/attachments/" + attachmentId + "/download", "buyer").andExpect(status().isConflict());
        assertThat(auditCount("BID_ATTACHMENT_OPENED")).isZero();
    }

    private String outcomeFor(long lotId, long supplierOrgId) {
        return jdbc.queryForObject(
                "SELECT o.outcome FROM bid_opening o JOIN bid b ON b.id = o.bid_id "
                        + "WHERE o.lot_id = ? AND b.supplier_org_id = ?",
                String.class, lotId, supplierOrgId);
    }

    private long createReadyBidAttachment(long lotId, String username) throws Exception {
        byte[] plain = "hello".getBytes(UTF_8);
        ResultActions created = postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", BID_NAME, PDF_TYPE, plain.length, Hashes.sha256Hex(plain)), username);
        created.andExpect(status().isCreated());
        long attachmentId = json(created).path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, new byte[plain.length + 16]);
        postAs("/api/attachments/" + attachmentId + "/complete", username).andExpect(status().isOk());
        return attachmentId;
    }

    private SealedEnvelope envelopeWithAttachment(long attachmentId, long priceCents) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("priceCents", priceCents);
        payload.put("remark", "");
        Map<String, Object> attachment = new LinkedHashMap<>();
        attachment.put("id", attachmentId);
        attachment.put("key", KEY_B64);
        attachment.put("iv", IV_B64);
        payload.put("attachment", attachment);
        return sealCodec.encryptForClient(objectMapper.writeValueAsBytes(payload));
    }

    private ResultActions submitWithAttachment(String username, long lotId, String idempotencyKey,
                                               SealedEnvelope envelope, Long attachmentId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("keyId", envelope.keyId());
        body.put("wrappedKey", envelope.wrappedKey());
        body.put("iv", envelope.iv());
        body.put("ciphertext", envelope.ciphertext());
        if (attachmentId != null) {
            body.put("attachmentId", attachmentId);
        }
        return mvc.perform(post("/api/lots/" + lotId + "/bids")
                .with(httpBasic(username, PASSWORD))
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private void assignExpertPanel(long lotId) {
        int updated = jdbc.update("UPDATE lot_extension SET expert_reviewer_user_id = ?, expert_scorer_ids = ? "
                + "WHERE lot_id = ?", reviewerId, Long.toString(expert1Id), lotId);
        assertThat(updated).isEqualTo(1);
    }

    private void insertOtherBuyer() {
        jdbc.update("INSERT INTO organization (region_code, name, org_type, credit_code, enabled, created_at) "
                + "VALUES ('TEST-REGION', '其他采购单位', 'PURCHASER', 'TEST-OTHER-ATTACHMENT-BUYER', 1, UTC_TIMESTAMP(3))");
        Long orgId = jdbc.queryForObject(
                "SELECT id FROM organization WHERE credit_code = 'TEST-OTHER-ATTACHMENT-BUYER'", Long.class);
        jdbc.update("INSERT INTO sys_user (username, password_hash, display_name, role, org_id, enabled, created_at) "
                        + "VALUES ('buyer2', ?, '其他采购人', 'PURCHASER', ?, 1, UTC_TIMESTAMP(3))",
                passwordEncoder.encode(PASSWORD), orgId);
    }

    private static byte[] filled(int length, byte value) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, value);
        return bytes;
    }
}
