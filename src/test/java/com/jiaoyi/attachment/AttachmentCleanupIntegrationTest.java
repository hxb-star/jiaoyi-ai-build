package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.common.Hashes;

/**
 * 过期 PENDING 上传意图的回收测试：元数据置为 DELETED，并尽量删除暂存对象。
 */
class AttachmentCleanupIntegrationTest extends AttachmentIntegrationTestBase {

    private static final String PDF_TYPE = "application/pdf";

    @Autowired AttachmentCleanupService cleanup;

    @Test
    void stalePendingTenderIsMarkedDeletedAndStagingObjectRemoved() throws Exception {
        long lotId = createDraftLot();
        byte[] bytes = "过期招标上传意图".getBytes(UTF_8);
        long attachmentId = createTenderIntent(lotId, "过期.pdf", bytes).path("id").asLong();
        String stagingKey = objectKey(attachmentId);
        attachmentStorage.put(stagingKey, bytes);

        clock.set(T0.plusSeconds(899));
        assertThat(cleanup.cleanupStalePending()).isZero();
        assertThat(attachmentStatus(attachmentId)).isEqualTo("PENDING");
        assertThat(attachmentStorage.get(stagingKey)).isEqualTo(bytes);

        clock.set(T0.plusSeconds(901));
        assertThat(cleanup.cleanupStalePending()).isEqualTo(1);
        assertThat(attachmentStatus(attachmentId)).isEqualTo("DELETED");
        assertThat(attachmentStorage.get(stagingKey)).isNull();
        postAs("/api/attachments/" + attachmentId + "/complete", "buyer")
                .andExpect(status().isConflict());
    }

    @Test
    void stalePendingBidIsMarkedDeletedAndStagingObjectRemoved() throws Exception {
        long lotId = createPublishedLot("投标附件过期清理", 1_000_000L,
                T0.plus(Duration.ofMinutes(30)), 3600);
        byte[] plain = "待清理投标文件".getBytes(UTF_8);
        ResultActions created = postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("BID", "投标.pdf", PDF_TYPE, plain.length, Hashes.sha256Hex(plain)), "supplier_a");
        created.andExpect(status().isCreated());
        long attachmentId = json(created).path("id").asLong();
        String stagingKey = objectKey(attachmentId);
        attachmentStorage.put(stagingKey, new byte[plain.length + 16]);

        clock.set(T0.plusSeconds(901));
        assertThat(cleanup.cleanupStalePending()).isEqualTo(1);
        assertThat(attachmentStatus(attachmentId)).isEqualTo("DELETED");
        assertThat(attachmentStorage.get(stagingKey)).isNull();
    }

    @Test
    void cleanupLeavesFreshPendingAndReadyAttachmentsUntouched() throws Exception {
        long lotId = createDraftLot();
        byte[] readyBytes = "已确认招标文件".getBytes(UTF_8);
        long readyId = createTenderIntent(lotId, "已确认.pdf", readyBytes).path("id").asLong();
        String readyStagingKey = objectKey(readyId);
        attachmentStorage.put(readyStagingKey, readyBytes);
        postAs("/api/attachments/" + readyId + "/complete", "buyer").andExpect(status().isOk());
        String finalKey = objectKey(readyId);

        clock.set(T0.plusSeconds(901));
        byte[] freshBytes = "新建招标文件".getBytes(UTF_8);
        long freshId = createTenderIntent(lotId, "新建.pdf", freshBytes).path("id").asLong();

        assertThat(cleanup.cleanupStalePending()).isZero();
        assertThat(attachmentStatus(readyId)).isEqualTo("READY");
        assertThat(attachmentStorage.get(finalKey)).isEqualTo(readyBytes);
        assertThat(attachmentStatus(freshId)).isEqualTo("PENDING");
    }

    private JsonNode createTenderIntent(long lotId, String fileName, byte[] bytes) throws Exception {
        ResultActions created = postJson("/api/lots/" + lotId + "/attachments",
                uploadRequest("TENDER", fileName, PDF_TYPE, bytes.length, Hashes.sha256Hex(bytes)), "buyer");
        created.andExpect(status().isCreated());
        return json(created);
    }

    private String objectKey(long attachmentId) {
        return jdbc.queryForObject(
                "SELECT object_key FROM attachment WHERE id = ?", String.class, attachmentId);
    }

    private String attachmentStatus(long attachmentId) {
        return jdbc.queryForObject(
                "SELECT status FROM attachment WHERE id = ?", String.class, attachmentId);
    }
}
