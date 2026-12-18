package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.evaluation.EvaluationService;
import com.jiaoyi.evaluation.EvaluationSummary;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.lifecycle.LifecycleWorker.TickSummary;
import com.jiaoyi.lifecycle.PublicityService;
import com.jiaoyi.lifecycle.PublicitySummary;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;
import com.jiaoyi.support.IntegrationTestBase;
import com.jiaoyi.support.TestClockConfig;

class TenderingFlowIntegrationTest extends IntegrationTestBase {

    @Autowired LifecycleWorker worker;
    @Autowired OpeningService openingService;
    @Autowired EvaluationService evaluationService;
    @Autowired PublicityService publicityService;

    @Test
    void endToEndFromDraftThroughAutomaticOpeningEvaluationPublicityAwardAndArchive() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long maxPrice = 1_000_000L; // 10,000.00 元
        long publicitySeconds = 3600;

        // --- Draft, visibility, ownership and publication freeze ---
        ResultActions created = postJson("/api/lots", draft("小额办公设备采购", maxPrice, deadline, publicitySeconds), "buyer");
        created.andExpect(status().isCreated());
        JsonNode createdJson = json(created);
        long lotId = createdJson.path("lot").path("id").asLong();
        assertThat(createdJson.path("project").path("projectNo").asText()).startsWith("CG-");
        assertThat(createdJson.path("lot").path("status").asText()).isEqualTo("DRAFT");
        assertThat(createdJson.path("lot").path("bidDeadline").asText()).isEqualTo(deadline.toString());
        assertThat(createdJson.path("lot").path("evaluationRule").asText()).isEqualTo("LOWEST_PRICE_V1");
        assertThat(createdJson.path("lot").path("manage").asBoolean()).isTrue();

        // Suppliers must not see a draft or alter it.
        mvc.perform(get("/api/lots/" + lotId).with(httpAuth("supplier_a"))).andExpect(status().isNotFound());
        putJson("/api/lots/" + lotId, draft("篡改名称", maxPrice, deadline, publicitySeconds), "supplier_a")
                .andExpect(status().isForbidden());
        postAs("/api/lots/" + lotId + "/publish", "supplier_a").andExpect(status().isForbidden());

        // The owning purchaser can edit only while DRAFT.
        ResultActions updated = putJson("/api/lots/" + lotId,
                draft("小额办公设备采购（更正名称）", maxPrice, deadline, publicitySeconds), "buyer");
        updated.andExpect(status().isOk());
        assertThat(json(updated).path("lot").path("name").asText()).isEqualTo("小额办公设备采购（更正名称）");
        // A different purchaser organisation is not represented by the fixture; suppliers/regulator are checked at action time.

        ResultActions published = postAs("/api/lots/" + lotId + "/publish", "buyer");
        published.andExpect(status().isOk());
        JsonNode publishedJson = json(published);
        assertThat(publishedJson.path("lot").path("status").asText()).isEqualTo("PUBLISHED");
        assertThat(publishedJson.path("lot").path("publishedAt").asText()).isEqualTo(T0.toString());

        putJson("/api/lots/" + lotId, draft("发布后改条款", maxPrice, deadline, publicitySeconds), "buyer")
                .andExpect(status().isConflict());
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isConflict());

        // --- Sealed submissions, resubmission and idempotency ---
        clock.set(T0.plus(Duration.ofMinutes(1)));
        SealedEnvelope envelopeB = envelopeFor(800_000);
        String keyB = "idem-b-00000001";
        ResultActions submittedB = submitEnvelope("supplier_b", lotId, keyB, envelopeB);
        submittedB.andExpect(status().isOk());
        JsonNode receiptB = json(submittedB);
        assertThat(receiptB.path("versionNo").asInt()).isEqualTo(1);
        assertThat(receiptB.path("ciphertextSha256").asText()).hasSize(64);
        long bidB = receiptB.path("bidId").asLong();

        // Replaying the exact request is idempotent: no new version and no second audit event.
        ResultActions replayB = submitEnvelope("supplier_b", lotId, keyB, envelopeB);
        replayB.andExpect(status().isOk());
        assertThat(json(replayB)).isEqualTo(receiptB);

        // Same key with a different sealed request must be rejected.
        ResultActions reusedKey = submitEnvelope("supplier_b", lotId, keyB, envelopeFor(750_000));
        reusedKey.andExpect(status().isConflict());
        assertThat(json(reusedKey).path("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        clock.set(T0.plus(Duration.ofMinutes(2)));
        ResultActions submittedC = submitEnvelope("supplier_c", lotId, "idem-c-00000001", envelopeFor(1_200_000));
        submittedC.andExpect(status().isOk());

        clock.set(T0.plus(Duration.ofMinutes(3)));
        SealedEnvelope envelopeA1 = envelopeFor(700_000);
        submitEnvelope("supplier_a", lotId, "idem-a-00000001", envelopeA1).andExpect(status().isOk());

        clock.set(T0.plus(Duration.ofMinutes(4)));
        SealedEnvelope envelopeA2 = envelopeFor(900_000);
        String keyA2 = "idem-a-00000002";
        ResultActions submittedA2 = submitEnvelope("supplier_a", lotId, keyA2, envelopeA2);
        submittedA2.andExpect(status().isOk());
        JsonNode receiptA2 = json(submittedA2);
        assertThat(receiptA2.path("versionNo").asInt()).isEqualTo(2);

        // No accidental additional rows from the idempotent replay.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision WHERE bid_id = ?", Integer.class, bidB))
                .isEqualTo(1);

        // Sealed storage: only ciphertext/key envelope/hash metadata is present before opening.
        List<Map<String, Object>> revisions = jdbc.queryForList("SELECT * FROM bid_revision");
        String serializedRows = revisions.toString();
        assertThat(serializedRows).doesNotContain("800000").doesNotContain("900000")
                .doesNotContain("700000").doesNotContain("密封报价文件");
        Integer priceColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'bid_revision' AND column_name = 'price_cents'", Integer.class);
        assertThat(priceColumns).isZero();
        List<String> sealedAuditDetails = jdbc.queryForList(
                "SELECT details_json FROM audit_log WHERE action = 'BID_SEALED'", String.class);
        assertThat(sealedAuditDetails).hasSize(4)
                .noneMatch(d -> d.contains("800000") || d.contains("900000") || d.contains("700000"));

        // Before opening, the supplier only sees own receipt metadata; no prices or competitors exist in the response.
        JsonNode beforeOpen = detail("supplier_a", lotId);
        assertThat(beforeOpen.path("lot").path("status").asText()).isEqualTo("PUBLISHED");
        assertThat(beforeOpen.path("openingResults")).isEmpty();
        assertThat(beforeOpen.path("evaluationResults")).isEmpty();
        assertThat(beforeOpen.path("winner").isNull()).isTrue();
        assertThat(beforeOpen.path("myBid").path("status").asText()).isEqualTo("SEALED");
        assertThat(beforeOpen.path("myBid").path("currentVersion").asInt()).isEqualTo(2);
        assertThat(beforeOpen.path("myBid").has("priceCents")).isFalse();
        assertThat(beforeOpen.path("myBid").toString()).doesNotContain("900000").doesNotContain("700000");
        JsonNode supplierViewOfOtherBid = detail("supplier_c", lotId);
        assertThat(supplierViewOfOtherBid.toString()).doesNotContain("900000").doesNotContain("800000");
        assertThat(supplierViewOfOtherBid.path("myBid").path("currentVersion").asInt()).isEqualTo(1);

        // Nothing opens before the deadline.
        assertThat(worker.runDueWork()).isEqualTo(new TickSummary(0, 0, 0, 0));
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("PUBLISHED");

        // --- Deadline boundary and opening ---
        clock.set(deadline);
        ResultActions late = submitEnvelope("supplier_b", lotId, "idem-b-late-0001", envelopeFor(100_000));
        late.andExpect(status().isConflict());
        assertThat(json(late).path("code").asText()).isEqualTo("BIDDING_CLOSED");

        // A retry of a request already accepted before the deadline returns its original receipt after the deadline.
        ResultActions replayAfterDeadline = submitEnvelope("supplier_a", lotId, keyA2, envelopeA2);
        replayAfterDeadline.andExpect(status().isOk());
        assertThat(json(replayAfterDeadline)).isEqualTo(receiptA2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid", Integer.class)).isEqualTo(3);

        OpeningSummary opened = openingService.openLot(lotId);
        assertThat(opened.transitioned()).isTrue();
        assertThat(opened.status()).isEqualTo("OPENED");
        assertThat(opened.openedAt()).isEqualTo(deadline);
        assertThat(opened.sealedBids()).isEqualTo(3);
        assertThat(opened.decrypted()).isEqualTo(3);
        assertThat(opened.invalid()).isZero();

        // A retry must not duplicate opening records or events.
        OpeningSummary openingRetry = openingService.openLot(lotId);
        assertThat(openingRetry.transitioned()).isFalse();
        assertThat(openingRetry.status()).isEqualTo("OPENED");
        assertThat(openingRetry.openedAt()).isEqualTo(deadline);
        assertThat(openingRetry.decrypted()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_opening", Integer.class)).isEqualTo(3);
        assertThat(auditCount("LOT_OPENED")).isEqualTo(1);
        assertThat(auditCount("BID_OPENED")).isEqualTo(3);

        // After opening, the old lower version from supplier A must not participate.
        JsonNode afterOpen = detail("supplier_a", lotId);
        assertThat(afterOpen.path("lot").path("status").asText()).isEqualTo("OPENED");
        assertThat(afterOpen.path("openingResults")).hasSize(3);
        assertThat(afterOpen.path("evaluationResults")).isEmpty();
        Map<String, Long> openedPrices = new java.util.HashMap<>();
        for (JsonNode row : afterOpen.path("openingResults")) {
            openedPrices.put(row.path("supplierName").asText(), row.path("priceCents").asLong());
        }
        assertThat(openedPrices).containsEntry("乙供应商有限公司", 800_000L)
                .containsEntry("甲供应商有限公司", 900_000L).containsEntry("丙供应商有限公司", 1_200_000L);
        assertThat(afterOpen.toString()).doesNotContain("700000");

        // Submissions after the end of the bidding window are rejected.
        submitEnvelope("supplier_b", lotId, "idem-b-after-open", envelopeFor(100_000)).andExpect(status().isConflict());

        // --- Deterministic evaluation and idempotent retry ---
        EvaluationSummary evaluated = evaluationService.evaluateLot(lotId);
        assertThat(evaluated.transitioned()).isTrue();
        assertThat(evaluated.status()).isEqualTo("EVALUATED");
        assertThat(evaluated.winnerBidId()).isEqualTo(bidB);
        assertThat(evaluated.winnerSupplierOrgId()).isEqualTo(supplierBOrgId);
        assertThat(evaluated.winningPriceCents()).isEqualTo(800_000L);
        EvaluationSummary evaluationRetry = evaluationService.evaluateLot(lotId);
        assertThat(evaluationRetry.transitioned()).isFalse();
        assertThat(evaluationRetry.winnerBidId()).isEqualTo(bidB);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evaluation_result", Integer.class)).isEqualTo(3);
        assertThat(auditCount("LOT_EVALUATED")).isEqualTo(1);

        JsonNode afterEval = detail("supplier_b", lotId);
        assertThat(afterEval.path("lot").path("status").asText()).isEqualTo("EVALUATED");
        assertThat(afterEval.path("evaluationResults")).hasSize(3);
        // Candidate columns stay hidden until publicity actually starts.
        assertThat(afterEval.path("lot").path("candidateBidId").isNull()).isTrue();
        assertThat(afterEval.path("lot").path("candidatePriceCents").isNull()).isTrue();
        assertThat(afterEval.path("lot").path("awardable").asBoolean()).isFalse();
        assertThat(afterEval.path("winner").isNull()).isTrue();
        Map<String, JsonNode> evaluatedBySupplier = new java.util.HashMap<>();
        for (JsonNode row : afterEval.path("evaluationResults")) {
            evaluatedBySupplier.put(row.path("supplierName").asText(), row);
        }
        assertThat(evaluatedBySupplier.get("乙供应商有限公司").path("outcome").asText()).isEqualTo("VALID");
        assertThat(evaluatedBySupplier.get("乙供应商有限公司").path("rankNo").asInt()).isEqualTo(1);
        assertThat(evaluatedBySupplier.get("甲供应商有限公司").path("rankNo").asInt()).isEqualTo(2);
        assertThat(evaluatedBySupplier.get("甲供应商有限公司").path("priceCents").asLong()).isEqualTo(900_000L);
        assertThat(evaluatedBySupplier.get("丙供应商有限公司").path("outcome").asText()).isEqualTo("INVALID");
        assertThat(evaluatedBySupplier.get("丙供应商有限公司").path("reason").asText()).isEqualTo("报价超过最高限价");
        assertThat(evaluatedBySupplier.get("丙供应商有限公司").path("rankNo").isNull()).isTrue();
        List<String> bidStatuses = jdbc.queryForList(
                "SELECT CONCAT(supplier_org_id, ':', status) FROM bid ORDER BY supplier_org_id", String.class);
        assertThat(bidStatuses).containsExactlyInAnyOrder(
                supplierAOrgId + ":VALID", supplierBOrgId + ":VALID", supplierCOrgId + ":INVALID");

        // --- Candidate publicity ---
        PublicitySummary publicity = publicityService.startPublicity(lotId);
        assertThat(publicity.transitioned()).isTrue();
        assertThat(publicity.status()).isEqualTo("PUBLICITY");
        Instant publicityEnd = deadline.plusSeconds(publicitySeconds);
        assertThat(publicity.publicityEndAt()).isEqualTo(publicityEnd);
        PublicitySummary publicityRetry = publicityService.startPublicity(lotId);
        assertThat(publicityRetry.transitioned()).isFalse();
        assertThat(publicityRetry.publicityEndAt()).isEqualTo(publicityEnd);
        assertThat(auditCount("CANDIDATE_PUBLICITY_STARTED")).isEqualTo(1);
        JsonNode duringPublicity = detail("supplier_a", lotId);
        assertThat(duringPublicity.path("lot").path("status").asText()).isEqualTo("PUBLICITY");
        assertThat(duringPublicity.path("lot").path("publicityEndAt").asText()).isEqualTo(publicityEnd.toString());
        assertThat(duringPublicity.path("lot").path("candidatePriceCents").asLong()).isEqualTo(800_000L);
        assertThat(duringPublicity.path("lot").path("awardable").asBoolean()).isFalse();
        assertThat(duringPublicity.path("winner").path("supplierName").asText()).isEqualTo("乙供应商有限公司");
        assertThat(duringPublicity.path("winner").path("priceCents").asLong()).isEqualTo(800_000L);

        // Once everything is public, further retries still do nothing.
        int auditBeforeRetry = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        assertThat(worker.runDueWork()).isEqualTo(new TickSummary(0, 0, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class)).isEqualTo(auditBeforeRetry);

        // --- Publicity gate, authorisation and award ---
        clock.set(deadline.plusSeconds(1800));
        ResultActions earlyAward = postAs("/api/lots/" + lotId + "/award", "buyer");
        earlyAward.andExpect(status().isConflict());
        assertThat(json(earlyAward).path("code").asText()).isEqualTo("PUBLICITY_NOT_ENDED");
        assertThat(detail("buyer", lotId).path("lot").path("awardable").asBoolean()).isFalse();
        postAs("/api/lots/" + lotId + "/award", "supervisor").andExpect(status().isForbidden());
        postAs("/api/lots/" + lotId + "/award", "supplier_b").andExpect(status().isForbidden());
        assertThat(detail("buyer", lotId).path("lot").path("status").asText()).isEqualTo("PUBLICITY");

        clock.set(publicityEnd);
        assertThat(detail("buyer", lotId).path("lot").path("awardable").asBoolean()).isTrue();
        ResultActions awarded = postAs("/api/lots/" + lotId + "/award", "buyer");
        awarded.andExpect(status().isOk());
        JsonNode awardedJson = json(awarded);
        assertThat(awardedJson.path("lot").path("status").asText()).isEqualTo("AWARDED");
        assertThat(awardedJson.path("lot").path("awardedBidId").asLong()).isEqualTo(bidB);
        assertThat(awardedJson.path("lot").path("awardedSupplierOrgId").asLong()).isEqualTo(supplierBOrgId);
        assertThat(awardedJson.path("lot").path("awardPriceCents").asLong()).isEqualTo(800_000L);
        assertThat(awardedJson.path("lot").path("awardedAt").asText()).isEqualTo(publicityEnd.toString());
        assertThat(auditCount("LOT_AWARDED")).isEqualTo(1);
        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isConflict());

        // --- Archive and immutability ---
        postAs("/api/lots/" + lotId + "/archive", "supplier_a").andExpect(status().isForbidden());
        int auditBeforeArchive = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        ResultActions archived = postAs("/api/lots/" + lotId + "/archive", "buyer");
        archived.andExpect(status().isOk());
        JsonNode archivedJson = json(archived);
        assertThat(archivedJson.path("lot").path("status").asText()).isEqualTo("ARCHIVED");
        assertThat(archivedJson.path("archive").path("snapshotSha256").asText()).hasSize(64);
        assertThat(archivedJson.path("archive").path("auditHeadHash").asText()).hasSize(64);
        assertThat(auditCount("LOT_ARCHIVED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class))
                .isEqualTo(auditBeforeArchive + 1);
        String snapshotJson = jdbc.queryForObject("SELECT snapshot_json FROM archive_record WHERE lot_id = ?",
                String.class, lotId);
        assertThat(Hashes.sha256Hex(snapshotJson)).isEqualTo(archivedJson.path("archive").path("snapshotSha256").asText());
        assertThat(snapshotJson).contains("LOWEST_PRICE_V1").contains("\"rankNo\":1").contains("\"status\":\"AWARDED\"");

        // Frozen and immutable after archive.
        submitEnvelope("supplier_a", lotId, "idem-a-after-arch", envelopeFor(500_000))
                .andExpect(status().isConflict());
        putJson("/api/lots/" + lotId, draft("归档后篡改", maxPrice, deadline, publicitySeconds), "buyer")
                .andExpect(status().isConflict());
        postAs("/api/lots/" + lotId + "/publish", "buyer").andExpect(status().isConflict());
        postAs("/api/lots/" + lotId + "/award", "buyer").andExpect(status().isConflict());
        assertThat(detail("supplier_a", lotId).path("lot").path("status").asText()).isEqualTo("ARCHIVED");

        // Archive retry returns the same snapshot atomically, without another audit entry.
        ResultActions archivedRetry = postAs("/api/lots/" + lotId + "/archive", "buyer");
        archivedRetry.andExpect(status().isOk());
        assertThat(json(archivedRetry).path("archive").path("snapshotSha256").asText())
                .isEqualTo(archivedJson.path("archive").path("snapshotSha256").asText());
        assertThat(auditCount("LOT_ARCHIVED")).isEqualTo(1);

        // --- Audit trail, authorisation and verification ---
        getAs("/api/lots/" + lotId + "/audit", "supplier_a").andExpect(status().isForbidden());
        getAs("/api/lots/" + lotId + "/audit", "supervisor").andExpect(status().isOk());
        ResultActions auditResult = getAs("/api/lots/" + lotId + "/audit", "buyer");
        auditResult.andExpect(status().isOk());
        JsonNode auditEntries = json(auditResult);
        List<String> actions = new ArrayList<>();
        for (JsonNode entry : auditEntries) {
            actions.add(entry.path("action").asText());
        }
        assertThat(actions).containsExactly(
                "PROJECT_CREATED", "DRAFT_UPDATED", "LOT_PUBLISHED",
                "BID_SEALED", "BID_SEALED", "BID_SEALED", "BID_SEALED",
                "LOT_OPENED", "BID_OPENED", "BID_OPENED", "BID_OPENED",
                "LOT_EVALUATED", "CANDIDATE_PUBLICITY_STARTED", "LOT_AWARDED", "LOT_ARCHIVED");
        // The snapshot's pinned audit head is the immediate predecessor of the archive event thanks to the chain-head lock.
        JsonNode archiveEvent = auditEntries.get(auditEntries.size() - 1);
        assertThat(archiveEvent.path("action").asText()).isEqualTo("LOT_ARCHIVED");
        assertThat(archiveEvent.path("prevHash").asText())
                .isEqualTo(archivedJson.path("archive").path("auditHeadHash").asText());

        getAs("/api/audit/verify", "supplier_a").andExpect(status().isForbidden());
        ResultActions verify = getAs("/api/audit/verify", "supervisor");
        verify.andExpect(status().isOk());
        JsonNode verification = json(verify);
        assertThat(verification.path("valid").asBoolean()).isTrue();
        assertThat(verification.path("brokenAtSeq").isNull()).isTrue();
        assertThat(verification.path("totalEntries").asInt()).isEqualTo(auditEntries.size());

        // Unauthenticated access is always rejected.
        mvc.perform(get("/api/lots")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/audit/verify")).andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor httpAuth(String username) {
        return org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .httpBasic(username, PASSWORD);
    }
}
