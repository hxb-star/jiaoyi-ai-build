package com.jiaoyi.evaluation;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.bid.BidRevision;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.opening.OpeningOutcome;
import com.jiaoyi.opening.OpeningRecord;
import com.jiaoyi.opening.OpeningRepository;

/**
 * Deterministic automatic evaluation of an opened lot. Rule version is frozen on
 * the lot at publication; inputs are the immutable opening records plus the
 * submittedAt of the opened revision. Evaluation rows, bid outcomes, lot state
 * and audit commit atomically; retry is a no-op after EVALUATED/FAILED.
 */
@Service
public class EvaluationService {

    private final LotRepository lots;
    private final OpeningRepository openings;
    private final EvaluationRepository evaluations;
    private final BidRepository bids;
    private final LowestPriceEvaluator evaluator;
    private final AuditService audit;
    private final TimeSource timeSource;

    public EvaluationService(LotRepository lots, OpeningRepository openings,
                             EvaluationRepository evaluations, BidRepository bids,
                             LowestPriceEvaluator evaluator, AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.openings = openings;
        this.evaluations = evaluations;
        this.bids = bids;
        this.evaluator = evaluator;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    @Transactional
    public EvaluationSummary evaluateLot(long lotId) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.OPENED) {
            if (lot.status().hasEvaluationDisclosure()) {
                return existing(lot);
            }
            throw ApiException.conflict("EVALUATE_NOT_ALLOWED", "当前状态不允许评审：" + lot.status());
        }
        if (!LowestPriceEvaluator.RULE_CODE.equals(lot.evaluationRule())) {
            throw ApiException.conflict("UNSUPPORTED_EVALUATION_RULE",
                    "标段绑定的评审规则不受当前版本支持：" + lot.evaluationRule());
        }

        List<OpeningRecord> openingRecords = openings.findByLot(lotId);
        List<OpeningCandidate> candidates = new ArrayList<>();
        for (OpeningRecord opening : openingRecords) {
            BidRevision revision = bids.findRevision(opening.bidId(), opening.revisionNo())
                    .orElseThrow(() -> new IllegalStateException("开标记录缺少原始投标版本: bidId=" + opening.bidId()));
            boolean payloadValid = opening.outcome() == OpeningOutcome.DECRYPTED && opening.priceCents() != null;
            candidates.add(new OpeningCandidate(opening.bidId(), opening.supplierOrgId(), opening.priceCents(),
                    payloadValid, opening.reason(), revision.submittedAt()));
        }

        EvaluationOutcome outcome = evaluator.evaluate(lot.maxPriceCents(), candidates);
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        int validCount = 0;
        int invalidCount = 0;
        List<Map<String, Object>> trace = new ArrayList<>();
        for (EvaluationDecision decision : outcome.decisions()) {
            evaluations.insert(lotId, decision.bidId(), decision.supplierOrgId(),
                    decision.valid() ? "VALID" : "INVALID", decision.priceCents(), decision.reason(),
                    decision.rankNo(), now);
            if (bids.markEvaluated(decision.bidId(), decision.valid(), now) != 1) {
                throw new IllegalStateException("评审时投标状态异常: bidId=" + decision.bidId());
            }
            if (decision.valid()) {
                validCount++;
            } else {
                invalidCount++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("bidId", decision.bidId());
            item.put("supplierOrgId", decision.supplierOrgId());
            item.put("priceCents", decision.priceCents());
            item.put("outcome", decision.valid() ? "VALID" : "INVALID");
            item.put("reason", decision.reason());
            item.put("rankNo", decision.rankNo());
            trace.add(item);
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ruleCode", outcome.ruleCode());
        details.put("maxPriceCents", lot.maxPriceCents());
        details.put("evaluatedAt", now.toString());
        details.put("validBids", validCount);
        details.put("invalidBids", invalidCount);
        details.put("decisions", trace);

        if (outcome.winnerBidId() != null) {
            if (lots.markEvaluated(lotId, now, outcome.winnerBidId(), outcome.winnerSupplierOrgId(),
                    outcome.winningPriceCents()) != 1) {
                throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
            }
            details.put("winnerBidId", outcome.winnerBidId());
            details.put("winnerSupplierOrgId", outcome.winnerSupplierOrgId());
            details.put("winningPriceCents", outcome.winningPriceCents());
            audit.append(lotId, Actor.SYSTEM, "LOT_EVALUATED", details);
            return new EvaluationSummary(lotId, LotStatus.EVALUATED.name(), true, outcome.winnerBidId(),
                    outcome.winnerSupplierOrgId(), outcome.winningPriceCents(), null);
        }

        if (lots.markFailed(lotId, now, outcome.failureReason()) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
        }
        details.put("failureReason", outcome.failureReason());
        audit.append(lotId, Actor.SYSTEM, "LOT_FAILED", details);
        return new EvaluationSummary(lotId, LotStatus.FAILED.name(), true, null, null, null,
                outcome.failureReason());
    }

    private static EvaluationSummary existing(TenderLot lot) {
        if (lot.status() == LotStatus.FAILED) {
            return new EvaluationSummary(lot.id(), lot.status().name(), false, null, null, null, lot.failureReason());
        }
        return new EvaluationSummary(lot.id(), lot.status().name(), false, lot.candidateBidId(),
                lot.candidateSupplierOrgId(), lot.candidatePriceCents(), null);
    }
}
