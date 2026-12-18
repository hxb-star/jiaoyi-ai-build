package com.jiaoyi.lifecycle;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationService;
import com.jiaoyi.evaluation.EvaluationSummary;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;

/**
 * Due-work dispatcher. It is deliberately just a trigger: the database rows and
 * the per-lot transactional services are the source of truth. Failures on one
 * lot are logged and leave its prior state intact for the next tick.
 */
@Service
public class LifecycleWorker {

    private static final Logger log = LoggerFactory.getLogger(LifecycleWorker.class);

    private final LotRepository lots;
    private final OpeningService openingService;
    private final EvaluationService evaluationService;
    private final PublicityService publicityService;
    private final TimeSource timeSource;

    public LifecycleWorker(LotRepository lots, OpeningService openingService,
                           EvaluationService evaluationService, PublicityService publicityService,
                           TimeSource timeSource) {
        this.lots = lots;
        this.openingService = openingService;
        this.evaluationService = evaluationService;
        this.publicityService = publicityService;
        this.timeSource = timeSource;
    }

    public TickSummary runDueWork() {
        Instant now = timeSource.now();
        int opened = 0;
        int evaluated = 0;
        int publicityStarted = 0;
        int failed = 0;

        List<Long> due = lots.findIdsByStatusAndDeadlineAtOrBefore(LotStatus.PUBLISHED, now);
        for (Long lotId : due) {
            try {
                OpeningSummary result = openingService.openLot(lotId);
                if (result.transitioned()) {
                    opened++;
                }
            } catch (Exception e) {
                failed++;
                log.error("自动开标失败，保留原状态等待重试: lotId={}", lotId, e);
            }
        }
        for (Long lotId : lots.findIdsByStatus(LotStatus.OPENED)) {
            try {
                EvaluationSummary result = evaluationService.evaluateLot(lotId);
                if (result.transitioned()) {
                    evaluated++;
                }
            } catch (Exception e) {
                failed++;
                log.error("自动评审失败，保留 OPENED 等待重试: lotId={}", lotId, e);
            }
        }
        for (Long lotId : lots.findIdsByStatus(LotStatus.EVALUATED)) {
            try {
                PublicitySummary result = publicityService.startPublicity(lotId);
                if (result.transitioned()) {
                    publicityStarted++;
                }
            } catch (Exception e) {
                failed++;
                log.error("开始公示失败，保留 EVALUATED 等待重试: lotId={}", lotId, e);
            }
        }
        return new TickSummary(opened, evaluated, publicityStarted, failed);
    }

    public record TickSummary(int opened, int evaluated, int publicityStarted, int failed) {
    }
}
