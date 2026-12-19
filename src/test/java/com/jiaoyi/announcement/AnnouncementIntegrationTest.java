package com.jiaoyi.announcement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.support.IntegrationTestBase;

/** 公告只能在公示/定标事务提交后公开，正文只含公开信息。 */
class AnnouncementIntegrationTest extends IntegrationTestBase {

    @Autowired LifecycleWorker worker;

    @Test
    void announcementsAppearOnlyAfterPublicityAndAwardTransactionsCommit() throws Exception {
        Map<String, Object> draft = draft("公告测试项目", 1000000, T0.plusSeconds(3600), 60);
        long lotId = json(mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated())).path("lot").path("id").asLong();
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());

        JsonNode initial = json(mvc.perform(get("/api/public/announcements"))
                .andExpect(status().isOk()));
        assertThat(initial).isEmpty();

        submitEnvelope("supplier_a", lotId, "announcement-bid-a", envelopeFor(800000))
                .andExpect(status().isOk());
        JsonNode beforeOpening = json(mvc.perform(get("/api/public/announcements"))
                .andExpect(status().isOk()));
        assertThat(beforeOpening).isEmpty();

        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("PUBLICITY");

        ResultActions publicList = mvc.perform(get("/api/public/announcements"))
                .andExpect(status().isOk());
        JsonNode afterPublicity = json(publicList);
        assertThat(afterPublicity).hasSize(1);
        JsonNode candidate = afterPublicity.get(0);
        assertThat(candidate.path("announcementType").asText()).isEqualTo("CANDIDATE_PUBLICITY");
        assertThat(candidate.path("title").asText()).contains("候选人");
        assertThat(candidate.path("content").asText())
                .contains("甲供应商有限公司").contains("8000.00")
                .doesNotContain("ciphertext").doesNotContain("wrappedKey");
        long announcementId = candidate.path("id").asLong();
        JsonNode publicDetail = json(mvc.perform(get("/api/public/announcements/" + announcementId))
                .andExpect(status().isOk()));
        assertThat(publicDetail.path("content").asText()).contains("8000.00");

        // 草稿标段不能产生公告。
        Map<String, Object> draftOnly = draft("未发布项目", 1000000, T0.plusSeconds(7200), 60);
        mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draftOnly)))
                .andExpect(status().isCreated());

        clock.set(T0.plusSeconds(3662));
        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isOk());
        JsonNode afterAward = json(mvc.perform(get("/api/public/announcements"))
                .andExpect(status().isOk()));
        assertThat(afterAward).hasSize(2);
        boolean awardSeen = false;
        for (JsonNode announcement : afterAward) {
            if ("AWARD_RESULT".equals(announcement.path("announcementType").asText())) {
                awardSeen = true;
                assertThat(announcement.path("title").asText()).contains("中标");
                assertThat(announcement.path("content").asText()).contains("甲供应商有限公司").contains("8000.00");
            }
        }
        assertThat(awardSeen).isTrue();
    }
}
