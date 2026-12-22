package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.audit.AuditVerification;
import com.jiaoyi.support.IntegrationTestBase;

class AuditConcurrencyIntegrationTest extends IntegrationTestBase {

    @Autowired AuditService auditService;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void verificationUsesOneConsistentSnapshotAndDoesNotFalselyAlarmWhileAnotherTransactionAppends() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        final int totalEvents = 80;
        ExecutorService writer = Executors.newSingleThreadExecutor();
        Future<?> writing = writer.submit(() -> {
            try {
                for (int i = 0; i < totalEvents; i++) {
                    final int index = i;
                    tx.executeWithoutResult(status -> {
                        Map<String, Object> details = new LinkedHashMap<>();
                        details.put("index", index);
                        auditService.append(1L, Actor.SYSTEM, AuditAction.BID_SEALED, details);
                    });
                    Thread.sleep(1);
                }
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        });

        int verificationRounds = 0;
        try {
            while (!writing.isDone()) {
                AuditVerification verification = auditService.verify();
                verificationRounds++;
                if (!verification.valid()) {
                    failure.compareAndSet(null, new AssertionError(
                            "verify reported false break at seq=" + verification.brokenAtSeq()
                                    + " while entries were " + verification.totalEntries()));
                    break;
                }
                Thread.sleep(1);
            }
            writing.get(30, TimeUnit.SECONDS);
        } finally {
            writer.shutdownNow();
        }

        assertThat(failure.get()).isNull();
        assertThat(verificationRounds).isGreaterThan(0);
        AuditVerification finalVerification = auditService.verify();
        assertThat(finalVerification.valid()).isTrue();
        assertThat(finalVerification.totalEntries()).isEqualTo(totalEvents);
        assertThat(finalVerification.brokenAtSeq()).isNull();
    }
}
