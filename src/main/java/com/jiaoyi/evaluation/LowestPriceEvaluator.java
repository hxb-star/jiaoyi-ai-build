package com.jiaoyi.evaluation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * LOWEST_PRICE_V1 — the entire rule is deliberately code, versioned by rule code:
 *  - a valid bid must have a readable, legal payload and 0 < price <= ceiling;
 *  - valid bids rank by price ascending, then earlier server submission time, then bid id;
 *  - no valid bid -> no winner (failed lot).
 * The evaluator is pure and deterministic; no clock, I/O, random or mutable shared state.
 */
@Component
public class LowestPriceEvaluator {

    public static final String RULE_CODE = "LOWEST_PRICE_V1";

    public EvaluationOutcome evaluate(long maxPriceCents, List<OpeningCandidate> candidates) {
        if (maxPriceCents <= 0) {
            throw new IllegalArgumentException("最高限价必须大于 0");
        }
        List<EvaluationDecision> invalid = new ArrayList<>();
        for (OpeningCandidate c : candidates) {
            if (!c.payloadValid()) {
                String reason = c.invalidReason() == null || c.invalidReason().isBlank()
                        ? "密封投标文件无法解密或格式不合法" : c.invalidReason();
                invalid.add(new EvaluationDecision(c.bidId(), c.supplierOrgId(), null, false, reason, null));
            } else if (c.priceCents() == null || c.priceCents() <= 0) {
                invalid.add(new EvaluationDecision(c.bidId(), c.supplierOrgId(), c.priceCents(), false,
                        "报价不合法", null));
            } else if (c.priceCents() > maxPriceCents) {
                invalid.add(new EvaluationDecision(c.bidId(), c.supplierOrgId(), c.priceCents(), false,
                        "报价超过最高限价", null));
            }
        }

        Comparator<OpeningCandidate> order = Comparator
                .comparing(OpeningCandidate::priceCents)
                .thenComparing(OpeningCandidate::submittedAt)
                .thenComparingLong(OpeningCandidate::bidId);
        List<OpeningCandidate> ranked = new ArrayList<>();
        for (OpeningCandidate c : candidates) {
            boolean isValid = c.payloadValid() && c.priceCents() != null
                    && c.priceCents() > 0 && c.priceCents() <= maxPriceCents;
            if (isValid) {
                ranked.add(c);
            }
        }
        ranked.sort(order);

        List<EvaluationDecision> decisions = new ArrayList<>();
        OpeningCandidate winner = null;
        for (int i = 0; i < ranked.size(); i++) {
            OpeningCandidate c = ranked.get(i);
            if (i == 0) {
                winner = c;
            }
            decisions.add(new EvaluationDecision(c.bidId(), c.supplierOrgId(), c.priceCents(), true, null, i + 1));
        }
        invalid.sort(Comparator.comparingLong(EvaluationDecision::bidId));
        decisions.addAll(invalid);

        if (winner == null) {
            return new EvaluationOutcome(RULE_CODE, decisions, null, null, null, "无有效投标，项目流标");
        }
        return new EvaluationOutcome(RULE_CODE, decisions, winner.bidId(), winner.supplierOrgId(),
                winner.priceCents(), null);
    }
}
