package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.common.Hashes;

/**
 * 附件接口的 Redis 限流集成测试：超过每用户每分钟额度返回 429 与 Retry-After。
 */
@TestPropertySource(properties = {
        "app.rate-limit.upload-intent-per-minute=2",
        "app.rate-limit.complete-per-minute=2",
        "app.attachments.max-pending-bids-per-lot=100"
})
class AttachmentRateLimitIntegrationTest extends AttachmentIntegrationTestBase {

    private static final String PDF_TYPE = "application/pdf";
    private static final Instant DEADLINE = T0.plus(Duration.ofMinutes(10));

    @Test
    void uploadIntentIsRateLimitedPerUser() throws Exception {
        long lotId = createPublishedLot("上传限流测试", 1_000_000L, DEADLINE, 3600);
        byte[] plain = "限流测试".getBytes(UTF_8);
        var request = uploadRequest("BID", "投标.pdf", PDF_TYPE, plain.length, Hashes.sha256Hex(plain));

        postJson("/api/lots/" + lotId + "/attachments", request, "supplier_a").andExpect(status().isCreated());
        postJson("/api/lots/" + lotId + "/attachments", request, "supplier_a").andExpect(status().isCreated());

        ResultActions limited = postJson("/api/lots/" + lotId + "/attachments", request, "supplier_a")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        JsonNode body = json(limited);
        assertThat(body.path("code").asText()).isEqualTo("RATE_LIMITED");
        assertThat(body.path("message").asText()).contains("秒后重试");

        // 限流按用户隔离，其他供应商不受影响。
        postJson("/api/lots/" + lotId + "/attachments", request, "supplier_b").andExpect(status().isCreated());
    }

    @Test
    void completeUploadIsRateLimitedPerUser() throws Exception {
        long lotId = createPublishedLot("确认限流测试", 1_000_000L, DEADLINE, 3600);
        byte[] plain = "确认限流".getBytes(UTF_8);
        long[] ids = new long[2];
        for (int i = 0; i < ids.length; i++) {
            JsonNode intent = json(postJson("/api/lots/" + lotId + "/attachments",
                    uploadRequest("BID", "投标" + i + ".pdf", PDF_TYPE, plain.length, Hashes.sha256Hex(plain)),
                    "supplier_a").andExpect(status().isCreated()));
            ids[i] = intent.path("id").asLong();
            String stagingKey = jdbc.queryForObject(
                    "SELECT object_key FROM attachment WHERE id = ?", String.class, ids[i]);
            attachmentStorage.put(stagingKey, new byte[plain.length + 16]);
        }

        postAs("/api/attachments/" + ids[0] + "/complete", "supplier_a").andExpect(status().isOk());
        postAs("/api/attachments/" + ids[1] + "/complete", "supplier_a").andExpect(status().isOk());
        // 同一用户第三次调用确认接口（即使附件已 READY 的幂等重试）也受每分钟额度限制。
        postAs("/api/attachments/" + ids[0] + "/complete", "supplier_a")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        assertThat(jdbc.queryForObject("SELECT status FROM attachment WHERE id = ?", String.class, ids[0]))
                .isEqualTo("READY");
    }
}
