package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.bid.BidReceipt;
import com.jiaoyi.bid.BidService;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.evaluation.EvaluationService;
import com.jiaoyi.evaluation.EvaluationSummary;
import com.jiaoyi.lifecycle.LifecycleWorker;
import com.jiaoyi.lifecycle.PublicityService;
import com.jiaoyi.lifecycle.PublicitySummary;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;
import com.jiaoyi.support.IntegrationTestBase;

class ConcurrencyIntegrationTest extends IntegrationTestBase {

    @Autowired BidService bidService;
    @Autowired OpeningService openingService;
    @Autowired EvaluationService evaluationService;
    @Autowired PublicityService publicityService;
    @Autowired LifecycleWorker worker;

    @Test
    void sixConcurrentRetriesWithSameIdempotencyKeyProduceOneVersionAndOneAuditEvent() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("并发幂等提交测试", 1_000_000, deadline, 600);
        Instant submitAt = T0.plusSeconds(30);
        clock.set(submitAt);
        CurrentUser supplierA = currentUser("supplier_a");
        SealedEnvelope envelope = envelopeFor(850_000);
        String key = "idem-concurrent-same-01";

        List<BidReceipt> receipts = runConcurrently(6, () -> bidService.submit(lotId, supplierA, key, envelope));

        assertThat(receipts).hasSize(6);
        assertThat(receipts).extracting(BidReceipt::versionNo).containsOnly(1);
        assertThat(receipts).extracting(BidReceipt::bidId).containsOnly(receipts.get(0).bidId());
        assertThat(receipts).extracting(BidReceipt::ciphertextSha256).containsOnly(receipts.get(0).ciphertextSha256());
        assertThat(receipts).extracting(BidReceipt::submittedAt).containsOnly(submitAt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT current_version FROM bid WHERE lot_id = ?", Integer.class, lotId))
                .isEqualTo(1);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);
        assertThat(auditValid()).isTrue();
    }

    @Test
    void concurrentDifferentKeysAndSuppliersAreAllAcceptedAndOnlyLatestVersionPerSupplierCounts() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("并发不同供应商提交测试", 1_000_000, deadline, 600);
        clock.set(T0.plusSeconds(45));
        CurrentUser supplierA = currentUser("supplier_a");
        CurrentUser supplierB = currentUser("supplier_b");
        CurrentUser supplierC = currentUser("supplier_c");
        SealedEnvelope a1 = envelopeFor(900_000);
        SealedEnvelope a2 = envelopeFor(850_000);
        SealedEnvelope b1 = envelopeFor(800_000);
        SealedEnvelope c1 = envelopeFor(1_200_000);

        List<Callable<BidReceipt>> tasks = List.of(
                () -> bidService.submit(lotId, supplierA, "idem-concurrent-a-0001", a1),
                () -> bidService.submit(lotId, supplierA, "idem-concurrent-a-0002", a2),
                () -> bidService.submit(lotId, supplierB, "idem-concurrent-b-0001", b1),
                () -> bidService.submit(lotId, supplierC, "idem-concurrent-c-0001", c1));
        List<BidReceipt> receipts = runTasksConcurrently(tasks);

        assertThat(receipts).hasSize(4);
        List<BidReceipt> aReceipts = receipts.stream()
                .filter(r -> r.ciphertextSha256().equals(a1Sha(a1, a2)) || r.ciphertextSha256().equals(a2Sha(a1, a2)))
                .toList();
        assertThat(aReceipts).hasSize(2);
        assertThat(aReceipts).extracting(BidReceipt::versionNo).containsExactlyInAnyOrder(1, 2);
        assertThat(receipts.stream().filter(r -> !aReceipts.contains(r)).toList())
                .extracting(BidReceipt::versionNo).containsOnly(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT current_version FROM bid WHERE lot_id = ? AND supplier_org_id = ?",
                Integer.class, lotId, supplierAOrgId)).isEqualTo(2);
        assertThat(auditCount("BID_SEALED")).isEqualTo(4);
        assertThat(auditValid()).isTrue();

        clock.set(deadline);
        worker.runDueWork();
        JsonNode after = detail("supplier_a", lotId);
        assertThat(after.path("lot").path("status").asText()).isEqualTo("PUBLICITY");
        assertThat(after.path("evaluationResults")).hasSize(3);
        assertThat(after.path("winner").path("supplierName").asText()).isEqualTo("乙供应商有限公司");
        assertThat(after.path("winner").path("priceCents").asLong()).isEqualTo(800_000L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_opening", Integer.class)).isEqualTo(3);
        assertThat(auditCount("LOT_OPENED")).isEqualTo(1);
        assertThat(auditCount("BID_OPENED")).isEqualTo(3);
        assertThat(auditValid()).isTrue();
    }

    @Test
    void concurrentOpeningEvaluationAndPublicityEachTransitionExactlyOnce() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("并发开标评审公示测试", 1_000_000, deadline, 900);
        clock.set(T0.plusSeconds(20));
        submitEnvelope("supplier_a", lotId, "idem-race-a-0001", envelopeFor(900_000)).andExpect(status().isOk());
        submitEnvelope("supplier_b", lotId, "idem-race-b-0001", envelopeFor(800_000)).andExpect(status().isOk());
        clock.set(deadline);

        List<OpeningSummary> openings = runConcurrently(5, () -> openingService.openLot(lotId));
        assertThat(openings).filteredOn(OpeningSummary::transitioned).hasSize(1);
        assertThat(openings).extracting(OpeningSummary::status).containsOnly("OPENED");
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("OPENED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_opening", Integer.class)).isEqualTo(2);
        assertThat(auditCount("LOT_OPENED")).isEqualTo(1);
        assertThat(auditCount("BID_OPENED")).isEqualTo(2);

        List<EvaluationSummary> evaluations = runConcurrently(5, () -> evaluationService.evaluateLot(lotId));
        assertThat(evaluations).filteredOn(EvaluationSummary::transitioned).hasSize(1);
        assertThat(evaluations).extracting(EvaluationSummary::status).containsOnly("EVALUATED");
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("EVALUATED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evaluation_result", Integer.class)).isEqualTo(2);
        assertThat(auditCount("LOT_EVALUATED")).isEqualTo(1);

        List<PublicitySummary> publicities = runConcurrently(5, () -> publicityService.startPublicity(lotId));
        assertThat(publicities).filteredOn(PublicitySummary::transitioned).hasSize(1);
        assertThat(publicities).extracting(PublicitySummary::status).containsOnly("PUBLICITY");
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("PUBLICITY");
        assertThat(auditCount("CANDIDATE_PUBLICITY_STARTED")).isEqualTo(1);
        // Retried worker ticks must not produce any further transitions/events.
        int eventsAfterRace = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        assertThat(worker.runDueWork()).isEqualTo(new LifecycleWorker.TickSummary(0, 0, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class)).isEqualTo(eventsAfterRace);
        assertThat(auditValid()).isTrue();
    }

    private String a1Sha(SealedEnvelope a1, SealedEnvelope a2) {
        return sealCodec.ciphertextSha256(sealCodec.normalizeAndValidate(a1));
    }

    private String a2Sha(SealedEnvelope a1, SealedEnvelope a2) {
        return sealCodec.ciphertextSha256(sealCodec.normalizeAndValidate(a2));
    }

    private boolean auditValid() throws Exception {
        ResultActions verify = getAs("/api/audit/verify", "supervisor");
        verify.andExpect(status().isOk());
        return json(verify).path("valid").asBoolean();
    }

    private <T> List<T> runConcurrently(int count, Callable<T> task) throws Exception {
        List<Callable<T>> tasks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tasks.add(task);
        }
        return runTasksConcurrently(tasks);
    }

    private <T> List<T> runTasksConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("并发测试闸门等待超时");
                    }
                    return task.call();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}
