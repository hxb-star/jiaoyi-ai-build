package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.common.Hashes;

/**
 * 投标附件上传、完成确认和提交绑定的集成测试。
 */
class BidAttachmentIntegrationTest extends AttachmentIntegrationTestBase {

    private static final String BID_NAME = "投标文件.pdf";
    private static final String PDF_TYPE = "application/pdf";
    private static final Instant DEADLINE = T0.plus(Duration.ofMinutes(10));

    @Test
    void bidUploadRequiresSupplierAndOpenBidding() throws Exception {
        long lotId = createPublishedLot("投标附件测试", 1_000_000L, DEADLINE, 3600);
        byte[] declaredPlane = "hello".getBytes(UTF_8);
        Map<String, Object> request = uploadRequest("BID", BID_NAME, PDF_TYPE, declaredPlane.length,
                Hashes.sha256Hex(declaredPlane));

        // 先建一个草稿标段：供应商在草稿期申请 BID 上传应因状态冲突被拒绝。
        long draftLotId = createDraftLot();
        postJson("/api/lots/" + draftLotId + "/attachments", request, "supplier_a")
                .andExpect(status().isConflict());
        postJson("/api/lots/" + draftLotId + "/attachments", request, "buyer")
                .andExpect(status().isForbidden());

        postJson("/api/lots/" + lotId + "/attachments", request, "buyer")
                .andExpect(status().isForbidden());
        postJson("/api/lots/" + lotId + "/attachments", request, "supervisor")
                .andExpect(status().isForbidden());
        postJson("/api/lots/" + lotId + "/attachments", request, "expert1")
                .andExpect(status().isForbidden());

        ResultActions created = postJson("/api/lots/" + lotId + "/attachments", request, "supplier_a");
        created.andExpect(status().isCreated());
        JsonNode intent = json(created);
        assertThat(intent.path("status").asText()).isEqualTo("PENDING");
        long attachmentId = intent.path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, new byte[declaredPlane.length + 16]);

        clock.set(DEADLINE);
        postJson("/api/lots/" + lotId + "/attachments", request, "supplier_a")
                .andExpect(status().isConflict());
        postAs("/api/attachments/" + attachmentId + "/complete", "supplier_a")
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("PENDING");
    }

    @Test
    void bidCompleteChecksCiphertextSize() throws Exception {
        long lotId = createPublishedLot("投标附件大小测试", 1_000_000L, DEADLINE, 3600);
        byte[] plain = "hello".getBytes(UTF_8);
        JsonNode intent = createBidIntent(lotId);
        long attachmentId = intent.path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        assertThat(attachmentStorage.uploadPolicy(stagingKey).contentType()).isEqualTo("application/octet-stream");
        assertThat(attachmentStorage.uploadPolicy(stagingKey).contentLengthBytes())
                .isEqualTo(plain.length + 16);

        attachmentStorage.put(stagingKey, new byte[plain.length + 15]);
        postAs("/api/attachments/" + attachmentId + "/complete", "supplier_a")
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("PENDING");
        assertThat(auditCount("BID_ATTACHMENT_UPLOADED")).isZero();

        attachmentStorage.put(stagingKey, new byte[plain.length + 16]);
        postAs("/api/attachments/" + attachmentId + "/complete", "supplier_a")
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("READY");
        assertThat(auditCount("BID_ATTACHMENT_UPLOADED")).isEqualTo(1);
        postAs("/api/attachments/" + attachmentId + "/complete", "supplier_a")
                .andExpect(status().isOk());
        assertThat(auditCount("BID_ATTACHMENT_UPLOADED")).isEqualTo(1);
    }

    @Test
    void submitBindsReadyAttachmentAndIsIdempotent() throws Exception {
        long lotId = createPublishedLot("投标附件绑定测试", 1_000_000L, DEADLINE, 3600);
        long attachmentId = createReadyBidAttachment(lotId);
        SealedEnvelope envelope = envelopeFor(800_000);
        String key = "bid-attach-idem-1";

        ResultActions first = submitWithAttachment("supplier_a", lotId, key, envelope, attachmentId);
        first.andExpect(status().isOk());
        JsonNode receipt = json(first);
        long bidId = receipt.path("bidId").asLong();
        assertThat(receipt.path("versionNo").asInt()).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, bid_revision_id FROM attachment WHERE id = ?", attachmentId);
        assertThat(row.get("status")).isEqualTo("BOUND");
        Long revisionId = jdbc.queryForObject(
                "SELECT id FROM bid_revision WHERE bid_id = ? AND version_no = 1", Long.class, bidId);
        assertThat(((Number) row.get("bid_revision_id")).longValue()).isEqualTo(revisionId);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);

        ResultActions replay = submitWithAttachment("supplier_a", lotId, key, envelope, attachmentId);
        replay.andExpect(status().isOk());
        assertThat(json(replay)).isEqualTo(receipt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision WHERE lot_id = ?", Integer.class, lotId))
                .isEqualTo(1);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("BOUND");
    }

    @Test
    void submitRejectsForeignUnreadyOrMissingAttachment() throws Exception {
        long lotId = createPublishedLot("投标附件校验测试", 1_000_000L, DEADLINE, 3600);
        long readyByA = createReadyBidAttachment(lotId);
        long pendingByA = createBidIntent(lotId).path("id").asLong();
        SealedEnvelope envelopeB = envelopeFor(800_000);
        SealedEnvelope envelopeA = envelopeFor(700_000);

        submitWithAttachment("supplier_b", lotId, "bid-attach-foreign-1", envelopeB, readyByA)
                .andExpect(status().isForbidden());
        submitWithAttachment("supplier_a", lotId, "bid-attach-unready-1", envelopeA, pendingByA)
                .andExpect(status().isConflict());
        submitWithAttachment("supplier_a", lotId, "bid-attach-missing-1", envelopeA, 999_999L)
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, readyByA))
                .isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, pendingByA))
                .isEqualTo("PENDING");
    }

    @Test
    void idempotencyReplayWithDifferentAttachmentIsConflict() throws Exception {
        long lotId = createPublishedLot("投标附件幂等测试", 1_000_000L, DEADLINE, 3600);
        long attachmentA = createReadyBidAttachment(lotId);
        long attachmentB = createReadyBidAttachment(lotId);
        SealedEnvelope envelope = envelopeFor(800_000);
        String key = "bid-attach-idem-different";
        submitWithAttachment("supplier_a", lotId, key, envelope, attachmentA)
                .andExpect(status().isOk());

        submitWithAttachment("supplier_a", lotId, key, envelope, attachmentB)
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision WHERE lot_id = ?", Integer.class, lotId))
                .isEqualTo(1);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentB))
                .isEqualTo("READY");
    }

    @Test
    void limitsUnconfirmedPendingBidIntentsPerSupplierAndLot() throws Exception {
        long lotId = createPublishedLot("待确认投标附件上限测试", 1_000_000L, DEADLINE, 3600);
        long first = createBidIntent(lotId).path("id").asLong();
        createBidIntent(lotId);
        createBidIntent(lotId);

        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", BID_NAME, PDF_TYPE, "hello".getBytes(UTF_8).length,
                        Hashes.sha256Hex("hello".getBytes(UTF_8))), "supplier_a")
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attachment WHERE lot_id = ? AND owner_org_id = ? AND status = 'PENDING'",
                Integer.class, lotId, supplierAOrgId)).isEqualTo(3);

        // 其他供应商不受该上限影响。
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", BID_NAME, PDF_TYPE, "hello".getBytes(UTF_8).length,
                        Hashes.sha256Hex("hello".getBytes(UTF_8))), "supplier_b")
                .andExpect(status().isCreated());

        // 完成一个意图后释放名额，可以继续申请新的上传意图。
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, first);
        attachmentStorage.put(stagingKey, new byte["hello".getBytes(UTF_8).length + 16]);
        postAs("/api/attachments/" + first + "/complete", "supplier_a").andExpect(status().isOk());
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", BID_NAME, PDF_TYPE, "hello".getBytes(UTF_8).length,
                        Hashes.sha256Hex("hello".getBytes(UTF_8))), "supplier_a")
                .andExpect(status().isCreated());
    }

    @Test
    void newVersionRequiresNewAttachmentAndKeepsOldBound() throws Exception {
        long lotId = createPublishedLot("投标附件版本测试", 1_000_000L, DEADLINE, 3600);
        long attachmentA = createReadyBidAttachment(lotId);
        submitWithAttachment("supplier_a", lotId, "bid-attach-version-1", envelopeFor(800_000), attachmentA)
                .andExpect(status().isOk());
        long attachmentB = createReadyBidAttachment(lotId);
        submitWithAttachment("supplier_a", lotId, "bid-attach-version-2", envelopeFor(790_000), attachmentB)
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT current_version FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                Integer.class, lotId, supplierAOrgId)).isEqualTo(2);
        Map<String, Object> a = jdbc.queryForMap("""
                SELECT a.status, r.version_no
                FROM attachment a JOIN bid_revision r ON r.id = a.bid_revision_id
                WHERE a.id = ?
                """, attachmentA);
        Map<String, Object> b = jdbc.queryForMap("""
                SELECT a.status, r.version_no
                FROM attachment a JOIN bid_revision r ON r.id = a.bid_revision_id
                WHERE a.id = ?
                """, attachmentB);
        assertThat(a.get("status")).isEqualTo("BOUND");
        assertThat(((Number) a.get("version_no")).intValue()).isEqualTo(1);
        assertThat(b.get("status")).isEqualTo("BOUND");
        assertThat(((Number) b.get("version_no")).intValue()).isEqualTo(2);

        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierAOrgId)).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentA))
                .isEqualTo("BOUND");
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentB))
                .isEqualTo("BOUND");
    }

    private JsonNode createBidIntent(long lotId) throws Exception {
        byte[] plain = "hello".getBytes(UTF_8);
        ResultActions created = postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", BID_NAME, PDF_TYPE, plain.length, Hashes.sha256Hex(plain)), "supplier_a");
        created.andExpect(status().isCreated());
        return json(created);
    }

    private long createReadyBidAttachment(long lotId) throws Exception {
        JsonNode intent = createBidIntent(lotId);
        long attachmentId = intent.path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, new byte["hello".getBytes(UTF_8).length + 16]);
        postAs("/api/attachments/" + attachmentId + "/complete", "supplier_a").andExpect(status().isOk());
        return attachmentId;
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
}
