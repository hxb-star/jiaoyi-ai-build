package com.jiaoyi;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
}
