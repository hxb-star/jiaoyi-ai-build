package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.evaluation.EvaluationService;
import com.jiaoyi.evaluation.EvaluationSummary;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.lifecycle.LifecycleWorker.TickSummary;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;
import com.jiaoyi.support.IntegrationTestBase;

class EdgeCasesIntegrationTest extends IntegrationTestBase {

    @Autowired OpeningService openingService;
    @Autowired EvaluationService evaluationService;
    @Autowired LifecycleWorker worker;

    @Test
    void withdrawBeforeDeadlineAndResubmitCreatesNextVersionAndOnlyLatestIsOpened() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("撤回后重新密封测试", 1_000_000, deadline, 60);
        clock.set(T0.plusSeconds(60));
        SealedEnvelope oldLowBid = envelopeFor(700_000);
        submitEnvelope("supplier_a", lotId, "idem-a-withdraw-01", oldLowBid).andExpect(status().isOk());

        ResultActions withdrawn = postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a");
        withdrawn.andExpect(status().isOk());
        assertThat(json(withdrawn).path("myBid").path("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(json(withdrawn).path("myBid").path("currentVersion").asInt()).isEqualTo(1);
        assertThat(auditCount("BID_WITHDRAWN")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierAOrgId)).isEqualTo("WITHDRAWN");

        // Repeating the withdrawal while still in the bidding window is a harmless no-op.
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isOk());
        assertThat(auditCount("BID_WITHDRAWN")).isEqualTo(1);

        clock.set(T0.plusSeconds(120));
        submitEnvelope("supplier_a", lotId, "idem-a-resubmit-01", envelopeFor(750_000))
                .andExpect(status().isOk());
        submitEnvelope("supplier_b", lotId, "idem-b-edge-0001", envelopeFor(800_000))
                .andExpect(status().isOk());
        JsonNode resealed = detail("supplier_a", lotId);
        assertThat(resealed.path("myBid").path("status").asText()).isEqualTo("SEALED");
        assertThat(resealed.path("myBid").path("currentVersion").asInt()).isEqualTo(2);

        clock.set(deadline);
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_b").andExpect(status().isConflict());
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierBOrgId)).isEqualTo("SEALED");

        OpeningSummary opening = openingService.openLot(lotId);
        assertThat(opening.transitioned()).isTrue();
        assertThat(opening.sealedBids()).isEqualTo(2);
        assertThat(opening.decrypted()).isEqualTo(2);
        EvaluationSummary evaluation = evaluationService.evaluateLot(lotId);
        assertThat(evaluation.transitioned()).isTrue();
        assertThat(evaluation.winningPriceCents()).isEqualTo(750_000L);
        assertThat(evaluation.winnerSupplierOrgId()).isEqualTo(supplierAOrgId);
        JsonNode after = detail("buyer", lotId);
        assertThat(after.path("openingResults")).hasSize(2);
        assertThat(after.toString()).doesNotContain("700000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(3);
        assertThat(auditValid()).isTrue();
    }

    @Test
    void tamperedCiphertextIsRecordedInvalidAtOpeningWithoutBlockingOtherBids() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("密文篡改检测测试", 1_000_000, deadline, 60);
        clock.set(T0.plusSeconds(30));
        submitEnvelope("supplier_a", lotId, "idem-a-tamper-0001", envelopeFor(800_000))
                .andExpect(status().isOk());

        SealedEnvelope original = envelopeFor(700_000);
        byte[] ciphertext = Base64.getDecoder().decode(original.ciphertext());
        ciphertext[ciphertext.length - 1] ^= 0x01;
        SealedEnvelope tampered = new SealedEnvelope(original.keyId(), original.wrappedKey(), original.iv(),
                Base64.getEncoder().encodeToString(ciphertext));
        // A sealed envelope cannot be validated without decrypting; it is accepted as a sealed candidate and caught at opening.
        submitEnvelope("supplier_b", lotId, "idem-b-tamper-0001", tampered).andExpect(status().isOk());

        clock.set(deadline);
        OpeningSummary opening = openingService.openLot(lotId);
        assertThat(opening.transitioned()).isTrue();
        assertThat(opening.sealedBids()).isEqualTo(2);
        assertThat(opening.decrypted()).isEqualTo(1);
        assertThat(opening.invalid()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT outcome FROM bid_opening WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierBOrgId)).isEqualTo("INVALID");
        assertThat(jdbc.queryForObject("SELECT status FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierBOrgId)).isEqualTo("OPENED");

        EvaluationSummary evaluation = evaluationService.evaluateLot(lotId);
        assertThat(evaluation.transitioned()).isTrue();
        assertThat(evaluation.winnerSupplierOrgId()).isEqualTo(supplierAOrgId);
        assertThat(evaluation.winningPriceCents()).isEqualTo(800_000L);
        JsonNode after = detail("supplier_b", lotId);
        JsonNode bOpening = null;
        for (JsonNode row : after.path("openingResults")) {
            if ("乙供应商有限公司".equals(row.path("supplierName").asText())) {
                bOpening = row;
            }
        }
        assertThat(bOpening).isNotNull();
        assertThat(bOpening.path("outcome").asText()).isEqualTo("INVALID");
        assertThat(bOpening.path("priceCents").isNull()).isTrue();
        assertThat(bOpening.path("reason").asText()).contains("密文校验失败");
        for (JsonNode row : after.path("evaluationResults")) {
            if ("乙供应商有限公司".equals(row.path("supplierName").asText())) {
                assertThat(row.path("outcome").asText()).isEqualTo("INVALID");
                assertThat(row.path("rankNo").isNull()).isTrue();
                assertThat(row.path("reason").asText()).contains("密文校验失败");
            }
        }
        assertThat(jdbc.queryForObject("SELECT status FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                String.class, lotId, supplierBOrgId)).isEqualTo("INVALID");
        assertThat(auditValid()).isTrue();
    }

    @Test
    void onlyWithdrawnBidsLeadToFailedLotWhichCanBeArchivedButNotAwarded() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("流标归档测试", 1_000_000, deadline, 60);
        clock.set(T0.plusSeconds(10));
        submitEnvelope("supplier_a", lotId, "idem-a-only-withdrawn", envelopeFor(800_000))
                .andExpect(status().isOk());
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isOk());

        clock.set(deadline);
        // Repeating a withdrawal is idempotent only inside the bidding window; after the deadline it is rejected.
        postAs("/api/lots/" + lotId + "/bids/withdraw", "supplier_a").andExpect(status().isConflict());
        assertThat(auditCount("BID_WITHDRAWN")).isEqualTo(1);
        TickSummary firstTick = worker.runDueWork();
        assertThat(firstTick.opened()).isEqualTo(1);
        assertThat(firstTick.evaluated()).isEqualTo(1);
        assertThat(firstTick.publicityStarted()).isZero();
        assertThat(firstTick.failed()).isZero();

        JsonNode failed = detail("buyer", lotId);
        assertThat(failed.path("lot").path("status").asText()).isEqualTo("FAILED");
        assertThat(failed.path("lot").path("failureReason").asText()).isEqualTo("无有效投标，项目流标");
        assertThat(failed.path("openingResults")).isEmpty();
        assertThat(failed.path("evaluationResults")).isEmpty();
        assertThat(failed.path("winner").isNull()).isTrue();
        assertThat(failed.path("lot").path("evaluatedAt").isNull()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_opening", Integer.class)).isZero();
        assertThat(auditCount("LOT_OPENED")).isEqualTo(1);
        assertThat(auditCount("LOT_FAILED")).isEqualTo(1);
        assertThat(auditCount("CANDIDATE_PUBLICITY_STARTED")).isZero();

        int eventsAfterFirstTick = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        assertThat(worker.runDueWork()).isEqualTo(new TickSummary(0, 0, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class)).isEqualTo(eventsAfterFirstTick);

        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isConflict());
        ResultActions archived = postAs("/api/lots/" + lotId + "/archive", "buyer");
        archived.andExpect(status().isOk());
        JsonNode archivedJson = json(archived);
        assertThat(archivedJson.path("lot").path("status").asText()).isEqualTo("ARCHIVED");
        assertThat(archivedJson.path("archive").path("snapshotSha256").asText()).hasSize(64);
        assertThat(auditCount("LOT_ARCHIVED")).isEqualTo(1);
        assertThat(auditValid()).isTrue();
    }

    private boolean auditValid() throws Exception {
        JsonNode verification = json(getAs("/api/audit/verify", "supervisor").andExpect(status().isOk()));
        return verification.path("valid").asBoolean();
    }
}
