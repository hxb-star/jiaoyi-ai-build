package com.jiaoyi.attachment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Base64;

import org.junit.jupiter.api.Test;

/**
 * 验证预签名 POST 策略把对象键、内容类型和精确内容长度绑定在同一签名中。
 */
class MinioAttachmentStorageTest {

    @Test
    void presignPostBindsKeyContentTypeAndExactLengthRange() {
        MinioAttachmentStorage storage = new MinioAttachmentStorage(
                "http://127.0.0.1:9000/", "us-east-1", "access-key", "secret-key", "jiaoyi-attachments");

        AttachmentStorage.UploadGrant grant = storage.presignPost(
                "staging/test-key", "application/pdf", 123L, Duration.ofSeconds(300));

        assertThat(grant.url()).isEqualTo("http://127.0.0.1:9000/jiaoyi-attachments");
        assertThat(grant.fields())
                .containsEntry("key", "staging/test-key")
                .containsEntry("Content-Type", "application/pdf")
                .containsKeys("policy", "x-amz-signature", "x-amz-credential", "x-amz-date",
                        "x-amz-algorithm");
        String policyJson = new String(Base64.getDecoder().decode(grant.fields().get("policy")), UTF_8);
        assertThat(policyJson)
                .contains("staging/test-key")
                .contains("application/pdf")
                .contains("content-length-range")
                .contains("123");
    }
}
