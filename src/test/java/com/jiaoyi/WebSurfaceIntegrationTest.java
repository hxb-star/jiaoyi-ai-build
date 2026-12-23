package com.jiaoyi;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.allOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.jiaoyi.support.IntegrationTestBase;

class WebSurfaceIntegrationTest extends IntegrationTestBase {

    @Test
    void staticSpaIsPublicAndMissingStaticResourceIs404NotAnInternalError() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"login-form\"")));
        mvc.perform(get("/app.js")).andExpect(status().isOk());
        mvc.perform(get("/styles.css")).andExpect(status().isOk());
        mvc.perform(get("/favicon.ico")).andExpect(status().isNotFound());
    }

    @Test
    void publicKeyIsAvailableWithoutLoginButBusinessApisRequireAuthentication() throws Exception {
        MvcResult key = mvc.perform(get("/api/seal/public-key")).andExpect(status().isOk()).andReturn();
        org.assertj.core.api.Assertions.assertThat(key.getResponse().getContentAsString())
                .contains("RSA-OAEP-256").contains("envelopeVersion").doesNotContain("PRIVATE KEY");
        mvc.perform(get("/api/lots")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void phaseTwoSpaEntrypointsAndCallbackScriptArePresent() throws Exception {
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("data-user=\"expert1\""),
                        containsString("data-user=\"expert_reviewer\""),
                        containsString("supervision-filter-form"),
                        containsString("id=\"draft-evaluation-rule\""),
                        containsString("id=\"draft-bond\""),
                        containsString("id=\"draft-reviewer\""))));
        MvcResult appJs = mvc.perform(get("/app.js")).andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("/api/public/announcements"),
                        containsString("/api/supervision/lots"),
                        containsString("expert-review"),
                        containsString("bond-form"),
                        containsString("objection-form"),
                        containsString("supervision-filter-form"),
                        containsString("/simulate-success"),
                        containsString("tender-upload-form"),
                        containsString("bid-file"),
                        containsString("/attachments"),
                        containsString("crypto.subtle.decrypt"))))
                .andReturn();
        org.assertj.core.api.Assertions.assertThat(
                        appJs.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("模拟渠道成功");
        org.assertj.core.api.Assertions.assertThat(
                        appJs.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("摘要校验失败");
        org.assertj.core.api.Assertions.assertThat(Files.exists(Path.of("scripts/finance-callback.mjs")))
                .isTrue();
    }
}
