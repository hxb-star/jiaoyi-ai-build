package com.jiaoyi.attachment;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import com.jiaoyi.support.AttachmentTestConfig;
import com.jiaoyi.support.InMemoryAttachmentStorage;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 附件集成测试基类：继承真实 MySQL + MockMvc 夹具，注入内存对象存储并准备草稿辅助方法。
 */
@Import(AttachmentTestConfig.class)
public abstract class AttachmentIntegrationTestBase extends IntegrationTestBase {

    @Autowired
    protected InMemoryAttachmentStorage attachmentStorage;

    @BeforeEach
    void clearAttachmentStorage() {
        attachmentStorage.clear();
    }

    /** 创建一个采购人负责的附件测试草稿标段，返回标段 ID。 */
    protected long createDraftLot() throws Exception {
        var created = postJson("/api/lots", draft("附件测试项目", 1_000_000L,
                T0.plus(Duration.ofMinutes(10)), 3600), "buyer");
        created.andExpect(status().isCreated());
        return json(created).path("lot").path("id").asLong();
    }

    /** 构造上传意图请求体。 */
    protected Map<String, Object> uploadRequest(String kind, String fileName, String contentType,
                                                long sizeBytes, String sha256) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", kind);
        body.put("fileName", fileName);
        body.put("contentType", contentType);
        body.put("sizeBytes", sizeBytes);
        body.put("sha256", sha256);
        return body;
    }
}
