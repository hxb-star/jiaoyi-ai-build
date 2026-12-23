package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.common.Hashes;

/**
 * 招标文件附件的上传、完成、冻结、列表、下载与权限测试。
 */
class TenderAttachmentIntegrationTest extends AttachmentIntegrationTestBase {

    private static final String TENDER_NAME = "采购需求.pdf";
    private static final String PDF_TYPE = "application/pdf";

    @Test
    void tenderUploadCompletesAndPublishesToRegisteredViewers() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "采购需求正文".getBytes(UTF_8);
        JsonNode intent = createTenderIntent(lotId, TENDER_NAME, PDF_TYPE, bytes);
        long attachmentId = intent.path("id").asLong();

        assertThat(intent.path("status").asText()).isEqualTo("PENDING");
        assertThat(intent.path("uploadUrl").asText()).isNotBlank();
        assertThat(intent.path("uploadFields").path("Content-Type").asText()).isEqualTo(PDF_TYPE);
        assertThat(intent.path("uploadFields").path("policy").asText()).isNotBlank();
        assertThat(intent.path("expiresAt").asText()).isEqualTo(T0.plusSeconds(300).toString());

        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        assertThat(intent.path("uploadFields").path("key").asText()).isEqualTo(stagingKey);
        assertThat(attachmentStorage.uploadPolicy(stagingKey).contentType()).isEqualTo(PDF_TYPE);
        assertThat(attachmentStorage.uploadPolicy(stagingKey).contentLengthBytes()).isEqualTo(bytes.length);
        attachmentStorage.put(stagingKey, bytes);
        JsonNode completed = json(postAs("/api/attachments/" + attachmentId + "/complete", "buyer")
                .andExpect(status().isOk()));
        assertThat(completed.path("status").asText()).isEqualTo("READY");

        String finalKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        assertThat(finalKey).isNotEqualTo(stagingKey);
        assertThat(attachmentStorage.get(stagingKey)).isNull();
        assertThat(attachmentStorage.get(finalKey)).isEqualTo(bytes);

        JsonNode ownerList = json(getAs("/api/lots/" + lotId + "/attachments", "buyer")
                .andExpect(status().isOk()));
        assertThat(ownerList.path("tenderAttachments")).hasSize(1);
        assertThat(ownerList.path("tenderAttachments").get(0).path("id").asLong()).isEqualTo(attachmentId);
        assertThat(ownerList.path("bidAttachments")).isEmpty();
        assertThat(ownerList.path("myBidAttachment").isNull()).isTrue();

        getAs("/api/lots/" + lotId, "supplier_a").andExpect(status().isNotFound());
        getAs("/api/lots/" + lotId + "/attachments", "supplier_a").andExpect(status().isNotFound());
        getAs("/api/attachments/" + attachmentId + "/download", "supplier_a").andExpect(status().isNotFound());

        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());

        JsonNode supplierList = json(getAs("/api/lots/" + lotId + "/attachments", "supplier_a")
                .andExpect(status().isOk()));
        assertThat(supplierList.path("tenderAttachments")).hasSize(1);
        JsonNode download = json(getAs("/api/attachments/" + attachmentId + "/download", "supplier_a")
                .andExpect(status().isOk()));
        assertThat(download.path("encrypted").asBoolean()).isFalse();
        assertThat(download.path("url").asText()).isNotBlank();
        assertThat(download.path("fileName").asText()).isEqualTo(TENDER_NAME);
        assertThat(download.path("sizeBytes").asLong()).isEqualTo(bytes.length);
        assertThat(download.path("fileKey").isNull()).isTrue();
        assertThat(download.path("iv").isNull()).isTrue();
        assertThat(auditCount("TENDER_ATTACHMENT_ADDED")).isEqualTo(1);
    }

    @Test
    void publishRejectsPendingTenderAttachment() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "待上传招标文件".getBytes(UTF_8);
        JsonNode intent = createTenderIntent(lotId, TENDER_NAME, PDF_TYPE, bytes);
        long attachmentId = intent.path("id").asLong();

        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("DRAFT");

        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, bytes);
        postAs("/api/attachments/" + attachmentId + "/complete", "buyer").andExpect(status().isOk());
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("PUBLISHED");
    }

    @Test
    void tenderChangesAreFrozenAfterPublish() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "已发布招标文件".getBytes(UTF_8);
        long attachmentId = createReadyTenderAsset(lotId, bytes);
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());

        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", "追加.pdf", PDF_TYPE, bytes.length, Hashes.sha256Hex(bytes)), "buyer")
                .andExpect(status().isConflict());
        postAs("/api/attachments/" + attachmentId + "/complete", "buyer").andExpect(status().isConflict());
        mvc.perform(delete("/api/attachments/" + attachmentId).with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("READY");
    }

    @Test
    void tenderDeleteRemovesFileOnlyInDraft() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "待删除招标文件".getBytes(UTF_8);
        long attachmentId = createReadyTenderAsset(lotId, bytes);
        String finalKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);

        mvc.perform(delete("/api/attachments/" + attachmentId).with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isNoContent());
        JsonNode list = json(getAs("/api/lots/" + lotId + "/attachments", "buyer").andExpect(status().isOk()));
        assertThat(list.path("tenderAttachments")).isEmpty();
        assertThat(attachmentStorage.get(finalKey)).isNull();
        assertThat(auditCount("TENDER_ATTACHMENT_REMOVED")).isEqualTo(1);

        mvc.perform(delete("/api/attachments/" + attachmentId).with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isConflict());
        assertThat(auditCount("TENDER_ATTACHMENT_REMOVED")).isEqualTo(1);
    }

    @Test
    void tenderUploadRejectsBadMetadataAndUnauthorizedCallers() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "元数据校验".getBytes(UTF_8);
        String sha = Hashes.sha256Hex(bytes);

        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", "evil.exe", PDF_TYPE, bytes.length, sha), "buyer")
                .andExpect(status().isBadRequest());
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, 0, sha), "buyer")
                .andExpect(status().isBadRequest());
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, 104857601L, sha), "buyer")
                .andExpect(status().isBadRequest());
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, bytes.length, "not-a-sha"), "buyer")
                .andExpect(status().isBadRequest());
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, bytes.length, sha), "supplier_a")
                .andExpect(status().isForbidden());

        insertOtherBuyer();
        postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, bytes.length, sha), "buyer2")
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/lots/" + lotId + "/attachments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                uploadRequest("TENDER", TENDER_NAME, PDF_TYPE, bytes.length, sha))))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attachment", Integer.class)).isZero();
    }

    @Test
    void tenderCompleteRejectsSizeMismatch() throws Exception {
        long lotId = createDraftLot();
        byte[] declared = "1234567890".getBytes(UTF_8);
        byte[] actual = "123456789".getBytes(UTF_8);
        JsonNode intent = createTenderIntent(lotId, TENDER_NAME, PDF_TYPE, declared);
        long attachmentId = intent.path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, actual);

        postAs("/api/attachments/" + attachmentId + "/complete", "buyer").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, attachmentId))
                .isEqualTo("PENDING");
        assertThat(auditCount("TENDER_ATTACHMENT_ADDED")).isZero();
    }

    @Test
    void pendingTenderAttachmentIsVisibleAndDeletableByOwnerBeforePublish() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "未完成上传的招标文件".getBytes(UTF_8);
        JsonNode intent = createTenderIntent(lotId, TENDER_NAME, PDF_TYPE, bytes);
        long attachmentId = intent.path("id").asLong();

        JsonNode ownerList = json(getAs("/api/lots/" + lotId + "/attachments", "buyer")
                .andExpect(status().isOk()));
        assertThat(ownerList.path("tenderAttachments")).hasSize(1);
        JsonNode pending = ownerList.path("tenderAttachments").get(0);
        assertThat(pending.path("id").asLong()).isEqualTo(attachmentId);
        assertThat(pending.path("status").asText()).isEqualTo("PENDING");
        assertThat(pending.has("fileKey")).isFalse();
        getAs("/api/lots/" + lotId + "/attachments", "supplier_a").andExpect(status().isNotFound());

        mvc.perform(delete("/api/attachments/" + attachmentId).with(httpBasic("buyer", PASSWORD)))
                .andExpect(status().isNoContent());
        assertThat(json(getAs("/api/lots/" + lotId + "/attachments", "buyer").andExpect(status().isOk()))
                .path("tenderAttachments")).isEmpty();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        assertThat(auditCount("TENDER_ATTACHMENT_REMOVED")).isEqualTo(1);
    }

    private JsonNode createTenderIntent(long lotId, String fileName, String contentType, byte[] bytes)
            throws Exception {
        ResultActions actions = postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", fileName, contentType, bytes.length, Hashes.sha256Hex(bytes)), "buyer");
        actions.andExpect(status().isCreated());
        return json(actions);
    }

    private long createReadyTenderAsset(long lotId, byte[] bytes) throws Exception {
        JsonNode intent = createTenderIntent(lotId, TENDER_NAME, PDF_TYPE, bytes);
        long attachmentId = intent.path("id").asLong();
        String stagingKey = jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
        attachmentStorage.put(stagingKey, bytes);
        postAs("/api/attachments/" + attachmentId + "/complete", "buyer").andExpect(status().isOk());
        return attachmentId;
    }

    private void insertOtherBuyer() {
        jdbc.update("INSERT INTO organization (region_code, name, org_type, credit_code, enabled, created_at) "
                + "VALUES ('TEST-REGION', '其他采购单位', 'PURCHASER', 'TEST-OTHER-BUYER', 1, UTC_TIMESTAMP(3))");
        Long orgId = jdbc.queryForObject(
                "SELECT id FROM organization WHERE credit_code = 'TEST-OTHER-BUYER'", Long.class);
        jdbc.update("INSERT INTO sys_user (username, password_hash, display_name, role, org_id, enabled, created_at) "
                        + "VALUES ('buyer2', ?, '其他采购人', 'PURCHASER', ?, 1, UTC_TIMESTAMP(3))",
                passwordEncoder.encode(PASSWORD), orgId);
    }
}
