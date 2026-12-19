package com.jiaoyi.lifecycle;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationService;
import com.jiaoyi.evaluation.EvaluationSummary;
import com.jiaoyi.finance.FinanceSettlementService;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;

/**
 * 到期工作调度器。它刻意只充当触发器：数据库记录和各标段的事务服务
 * 才是事实来源。单个标段处理失败时会记录日志并保留其原有状态，
 * 留待下一个调度周期重试。
 */
@Service
public class LifecycleWorker {

    private static final Logger log = LoggerFactory.getLogger(LifecycleWorker.class);

    private final LotRepository lots;
    private final OpeningService openingService;
    private final EvaluationService evaluationService;
    private final PublicityService publicityService;
    private final FinanceSettlementService financeSettlement;
    private final TimeSource timeSource;

    public LifecycleWorker(LotRepository lots, OpeningService openingService,
                           EvaluationService evaluationService, PublicityService publicityService,
                           FinanceSettlementService financeSettlement, TimeSource timeSource) {
        this.lots = lots;
        this.openingService = openingService;
        this.evaluationService = evaluationService;
        this.publicityService = publicityService;
        this.financeSettlement = financeSettlement;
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
        try {
            financeSettlement.settleTerminalLots();
        } catch (Exception e) {
            failed++;
            log.error("担保结算补偿失败，将在下一轮重试", e);
        }
        return new TickSummary(opened, evaluated, publicityStarted, failed);
    }

    public record TickSummary(int opened, int evaluated, int publicityStarted, int failed) {
    }
}
