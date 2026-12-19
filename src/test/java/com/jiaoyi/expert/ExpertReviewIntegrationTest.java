package com.jiaoyi.expert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.support.IntegrationTestBase;

/** 专家独立评分、可见性、退回重评与复核确认的真实 MySQL 集成测试。 */
class ExpertReviewIntegrationTest extends IntegrationTestBase {

    @Autowired LifecycleWorker worker;

    @Test
    void publishRequiresValidPanelAndOnlyDraftCanChangeIt() throws Exception {
        long lotId = createExpertDraft();
        ResultActions noPanel = postAs("/api/lots/" + lotId + "/publish", "buyer");
        noPanel.andExpect(status().isConflict());
        assertThat(json(noPanel).path("code").asText()).isEqualTo("EXPERT_PANEL_REQUIRED");

        JsonNode experts = json(getAs("/api/expert-users", "buyer").andExpect(status().isOk()));
        assertThat(experts).hasSize(4);
        List<String> usernames = new ArrayList<>();
        for (JsonNode expert : experts) {
            usernames.add(expert.path("username").asText());
        }
        assertThat(usernames).contains("expert1", "expert2", "expert3", "expert_reviewer");

        ResultActions invalid = putJson("/api/lots/" + lotId + "/expert-panel",
                Map.of("scorerUserIds", List.of(expert1Id, expert1Id, expert2Id), "reviewerUserId", reviewerId),
                "buyer");
        invalid.andExpect(status().isBadRequest());
        assertThat(json(invalid).path("code").asText()).isEqualTo("EXPERT_PANEL_INVALID");

        configureValidPanel(lotId);
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        JsonNode supplierView = detail("supplier_a", lotId);
        assertThat(supplierView.path("lot").path("expertScorerIds")).isEmpty();
        assertThat(supplierView.path("lot").path("expertReviewerUserId").isNull()).isTrue();
        putJson("/api/lots/" + lotId + "/expert-panel",
                Map.of("scorerUserIds", List.of(expert1Id, expert2Id, expert3Id), "reviewerUserId", reviewerId),
                "buyer").andExpect(status().isConflict());
    }

    @Test
    void independentScoringReturnAndConfirmDriveTheCandidate() throws Exception {
        long lotId = createExpertLot();
        submitEnvelope("supplier_a", lotId, "expert-bid-a", envelopeFor(800000)).andExpect(status().isOk());
        submitEnvelope("supplier_b", lotId, "expert-bid-b", envelopeFor(850000)).andExpect(status().isOk());
        submitEnvelope("supplier_c", lotId, "expert-bid-c", envelopeFor(1200000)).andExpect(status().isOk());

        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("EXPERT_REVIEW");
        assertThat(detail("buyer", lotId).path("evaluationResults")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM expert_review WHERE lot_id = ?", Integer.class, lotId))
                .isEqualTo(1);
        worker.runDueWork();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM expert_review WHERE lot_id = ?", Integer.class, lotId))
                .isEqualTo(1);

        JsonNode detail = detail("buyer", lotId);
        List<Long> validBids = new ArrayList<>();
        for (JsonNode row : detail.path("openingResults")) {
            if (row.path("priceCents").asLong() <= 1000000L) {
                validBids.add(row.path("bidId").asLong());
            }
        }
        assertThat(validBids).hasSize(2);
        long bidA = validBids.get(0);
        long bidB = validBids.get(1);
        long bidC = -1;
        for (JsonNode row : detail.path("openingResults")) {
            if (row.path("priceCents").asLong() > 1000000L) {
                bidC = row.path("bidId").asLong();
            }
        }
        assertThat(bidC).isPositive();

        JsonNode expert1View = expertView("expert1", lotId, null);
        assertThat(expert1View.path("reviewStatus").asText()).isEqualTo("PENDING");
        assertThat(expert1View.path("myAssignmentRole").asText()).isEqualTo("SCORER");
        assertThat(expert1View.path("validBids")).hasSize(2);
        assertThat(expert1View.path("allScores").isNull()).isTrue();
        assertThat(expert1View.path("myScored").asBoolean()).isFalse();

        expertView("expert1", lotId, null);
        postScores("expert1", lotId, 1, List.of(score(bidA, 90), score(bidB, 70)))
                .andExpect(status().isOk());
        JsonNode expert2Before = expertView("expert2", lotId, null);
        assertThat(expert2Before.path("submittedCount").asInt()).isEqualTo(1);
        assertThat(expert2Before.path("allScores").isNull()).isTrue();
        assertThat(expert2Before.path("myScores")).isEmpty();
        assertThat(expert2Before.toString()).doesNotContain("\"score\":90");

        ResultActions duplicate = postScores("expert1", lotId, 1,
                List.of(score(bidA, 90), score(bidB, 70)));
        duplicate.andExpect(status().isConflict());
        assertThat(json(duplicate).path("code").asText()).isEqualTo("EXPERT_ALREADY_SCORED");

        ResultActions invalidScore = postScores("expert2", lotId, 1,
                List.of(score(bidA, 101), score(bidB, 80)));
        invalidScore.andExpect(status().isBadRequest());
        assertThat(json(invalidScore).path("code").asText()).isEqualTo("EXPERT_SCORE_INVALID");

        ResultActions coverage = postScores("expert2", lotId, 1, List.of(score(bidA, 60)));
        coverage.andExpect(status().isBadRequest());
        assertThat(json(coverage).path("code").asText()).isEqualTo("EXPERT_SCORE_COVERAGE");

        postScores("expert2", lotId, 1, List.of(score(bidA, 60), score(bidB, 80)))
                .andExpect(status().isOk());
        postScores("expert_reviewer", lotId, 1, List.of(score(bidA, 70), score(bidB, 75)))
                .andExpect(status().isForbidden());

        JsonNode waiting = expertView("expert_reviewer", lotId, null);
        assertThat(waiting.path("submittedCount").asInt()).isEqualTo(2);
        assertThat(waiting.path("allScores").isNull()).isTrue();
        ResultActions notReady = postJson("/api/lots/" + lotId + "/expert-review/confirm",
                Map.of("roundNo", 1), "expert_reviewer");
        notReady.andExpect(status().isConflict());
        assertThat(json(notReady).path("code").asText()).isEqualTo("EXPERT_REVIEW_NOT_READY");

        postScores("expert3", lotId, 1, List.of(score(bidA, 70), score(bidB, 95)))
                .andExpect(status().isOk());
        JsonNode ready = expertView("expert_reviewer", lotId, null);
        assertThat(ready.path("reviewStatus").asText()).isEqualTo("READY");
        assertThat(ready.path("allScores")).hasSize(6);
        JsonNode purchaserProgress = expertView("buyer", lotId, null);
        assertThat(purchaserProgress.path("myAssignmentRole").asText()).isEqualTo("PURCHASER");
        assertThat(purchaserProgress.path("allScores").isNull()).isTrue();
        assertThat(purchaserProgress.path("myScores")).isEmpty();

        JsonNode returned = json(postJson("/api/lots/" + lotId + "/expert-review/1/return",
                Map.of("reason", "请重新核对技术偏离"), "expert_reviewer").andExpect(status().isOk()));
        assertThat(returned.path("roundNo").asInt()).isEqualTo(2);
        assertThat(returned.path("reviewStatus").asText()).isEqualTo("PENDING");
        assertThat(returned.path("allScores").isNull()).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM expert_score WHERE lot_id = ? AND round_no = 1", Integer.class, lotId))
                .isEqualTo(6);

        JsonNode oldRoundForScorer = expertView("expert1", lotId, 1);
        assertThat(oldRoundForScorer.path("allScores").isNull()).isTrue();
        assertThat(oldRoundForScorer.path("myScores")).hasSize(2);

        ResultActions staleRound = postScores("expert1", lotId, 1,
                List.of(score(bidA, 80), score(bidB, 90)));
        staleRound.andExpect(status().isConflict());
        assertThat(json(staleRound).path("code").asText()).isEqualTo("EXPERT_ROUND_CHANGED");
        ResultActions notReadyRound2 = postJson("/api/lots/" + lotId + "/expert-review/confirm",
                Map.of("roundNo", 2), "expert_reviewer");
        notReadyRound2.andExpect(status().isConflict());

        postScores("expert1", lotId, 2, List.of(score(bidA, 70), score(bidB, 90)))
                .andExpect(status().isOk());
        postScores("expert2", lotId, 2, List.of(score(bidA, 80), score(bidB, 80)))
                .andExpect(status().isOk());
        postScores("expert3", lotId, 2, List.of(score(bidA, 90), score(bidB, 80)))
                .andExpect(status().isOk());
        JsonNode confirmed = json(postJson("/api/lots/" + lotId + "/expert-review/confirm",
                Map.of("roundNo", 2), "expert_reviewer").andExpect(status().isOk()));
        assertThat(confirmed.path("reviewStatus").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmed.path("lotStatus").asText()).isEqualTo("EVALUATED");
        assertThat(confirmed.path("allScores")).hasSize(6);

        JsonNode evaluated = detail("buyer", lotId);
        assertThat(evaluated.path("lot").path("status").asText()).isEqualTo("EVALUATED");
        assertThat(evaluated.path("evaluationResults")).hasSize(3);
        for (JsonNode row : evaluated.path("evaluationResults")) {
            if (row.path("outcome").asText().equals("VALID")) {
                assertThat(row.path("reason").asText()).contains("专家评审");
            }
        }
        // EVALUATED 期间候选字段仍按第一阶段设计隐藏；worker 启动公示后才公开候选人。
        assertThat(evaluated.path("lot").path("candidateSupplierOrgId").isNull()).isTrue();
        worker.runDueWork();
        JsonNode publicized = detail("buyer", lotId);
        assertThat(publicized.path("lot").path("status").asText()).isEqualTo("PUBLICITY");
        assertThat(publicized.path("lot").path("candidateSupplierOrgId").asLong()).isEqualTo(supplierBOrgId);
        assertThat(publicized.path("winner").path("supplierName").asText()).isEqualTo("乙供应商有限公司");

        ResultActions again = postJson("/api/lots/" + lotId + "/expert-review/confirm",
                Map.of("roundNo", 2), "expert_reviewer");
        again.andExpect(status().isConflict());
        assertThat(auditCount("EXPERT_REVIEW_CONFIRMED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evaluation_result WHERE lot_id = ?",
                Integer.class, lotId)).isEqualTo(3);

        JsonNode auditEntries = json(getAs("/api/lots/" + lotId + "/audit", "buyer")
                .andExpect(status().isOk()));
        boolean submittedSeen = false;
        for (JsonNode entry : auditEntries) {
            if ("EXPERT_SCORES_SUBMITTED".equals(entry.path("action").asText())) {
                submittedSeen = true;
                assertThat(entry.path("detailsJson").asText()).doesNotContain("\"score\":");
            }
        }
        assertThat(submittedSeen).isTrue();
    }

    @Test
    void expertRuleWithNoValidBidWritesInvalidResultsAndFails() throws Exception {
        long lotId = createExpertLot();
        submitEnvelope("supplier_a", lotId, "expert-invalid-only", envelopeFor(1200000))
                .andExpect(status().isOk());
        clock.set(T0.plusSeconds(3601));
        worker.runDueWork();

        JsonNode failed = detail("supplier_a", lotId);
        assertThat(failed.path("lot").path("status").asText()).isEqualTo("FAILED");
        assertThat(failed.path("openingResults")).hasSize(1);
        assertThat(failed.path("evaluationResults")).hasSize(1);
        assertThat(failed.path("evaluationResults").get(0).path("outcome").asText()).isEqualTo("INVALID");
        assertThat(failed.path("evaluationResults").get(0).path("reason").asText()).contains("最高限价");
        assertThat(failed.path("myBid").path("status").asText()).isEqualTo("INVALID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM expert_review WHERE lot_id = ?", Integer.class, lotId))
                .isZero();
    }

    private long createExpertDraft() throws Exception {
        Map<String, Object> draft = draft("专家评审测试项目", 1000000, T0.plusSeconds(3600), 60);
        draft.put("evaluationRule", "EXPERT_SCORE_V1");
        ResultActions created = mvc.perform(post("/api/lots").with(httpBasic("buyer", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draft)))
                .andExpect(status().isCreated());
        return json(created).path("lot").path("id").asLong();
    }

    private long createExpertLot() throws Exception {
        long lotId = createExpertDraft();
        configureValidPanel(lotId);
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isOk());
        return lotId;
    }

    private void configureValidPanel(long lotId) throws Exception {
        Map<String, Object> panel = new LinkedHashMap<>();
        panel.put("scorerUserIds", List.of(expert1Id, expert2Id, expert3Id));
        panel.put("reviewerUserId", reviewerId);
        putJson("/api/lots/" + lotId + "/expert-panel", panel, "buyer").andExpect(status().isOk());
    }

    private JsonNode expertView(String username, long lotId, Integer roundNo) throws Exception {
        String url = "/api/lots/" + lotId + "/expert-review" + (roundNo == null ? "" : "?roundNo=" + roundNo);
        return json(getAs(url, username).andExpect(status().isOk()));
    }

    private ResultActions postScores(String username, long lotId, int roundNo, List<Map<String, Object>> scores)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roundNo", roundNo);
        body.put("scores", scores);
        return postJson("/api/lots/" + lotId + "/expert-scores", body, username);
    }

    private static Map<String, Object> score(long bidId, int score) {
        return Map.of("bidId", bidId, "score", score);
    }
}
