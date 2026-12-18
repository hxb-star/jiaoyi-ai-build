package com.jiaoyi.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class LowestPriceEvaluatorTest {

    private final LowestPriceEvaluator evaluator = new LowestPriceEvaluator();
    private static final Instant T = Instant.parse("2026-01-10T08:05:00Z");

    private static OpeningCandidate valid(long bidId, long price, Instant at) {
        return new OpeningCandidate(bidId, bidId + 100, price, true, null, at);
    }

    private static EvaluationDecision decision(EvaluationOutcome outcome, long bidId) {
        return outcome.decisions().stream().filter(d -> d.bidId() == bidId).findFirst().orElseThrow();
    }

    @Test
    void lowestValidPriceWinsAndRanksAreSequential() {
        EvaluationOutcome outcome = evaluator.evaluate(10_000, List.of(
                valid(7, 1_200, T.plusSeconds(3)),
                valid(4, 900, T.plusSeconds(10)),
                valid(5, 1_100, T.plusSeconds(1))));

        assertThat(outcome.ruleCode()).isEqualTo("LOWEST_PRICE_V1");
        assertThat(outcome.winnerBidId()).isEqualTo(4L);
        assertThat(outcome.winningPriceCents()).isEqualTo(900L);
        assertThat(outcome.failureReason()).isNull();
        assertThat(outcome.decisions()).hasSize(3).allMatch(EvaluationDecision::valid);
        Map<Long, Integer> ranks = outcome.decisions().stream()
                .collect(Collectors.toMap(EvaluationDecision::bidId, EvaluationDecision::rankNo));
        assertThat(ranks).containsEntry(4L, 1).containsEntry(5L, 2).containsEntry(7L, 3);
    }

    @Test
    void ceilingIsInclusiveButAboveCeilingAndUnreadableAreInvalid() {
        EvaluationOutcome outcome = evaluator.evaluate(10_000, List.of(
                valid(1, 10_000, T),
                valid(2, 10_001, T),
                valid(3, 0, T),
                new OpeningCandidate(4, 104, null, false, "密文校验失败", T)));

        assertThat(outcome.winnerBidId()).isEqualTo(1L);
        assertThat(decision(outcome, 1).rankNo()).isEqualTo(1);
        assertThat(decision(outcome, 2).valid()).isFalse();
        assertThat(decision(outcome, 2).reason()).isEqualTo("报价超过最高限价");
        assertThat(decision(outcome, 2).rankNo()).isNull();
        assertThat(decision(outcome, 3).valid()).isFalse();
        assertThat(decision(outcome, 3).reason()).isEqualTo("报价不合法");
        assertThat(decision(outcome, 4).valid()).isFalse();
        assertThat(decision(outcome, 4).reason()).isEqualTo("密文校验失败");
    }

    @Test
    void equalPriceUsesEarlierSubmissionThenBidIdAsDeterministicTieBreakers() {
        EvaluationOutcome outcome = evaluator.evaluate(10_000, List.of(
                valid(30, 500, T),
                valid(20, 500, T),
                valid(10, 500, T.minusSeconds(1)),
                valid(40, 400, T.plusSeconds(30))));

        assertThat(outcome.winnerBidId()).isEqualTo(40L);
        assertThat(outcome.decisions()).filteredOn(EvaluationDecision::valid)
                .extracting(EvaluationDecision::bidId, EvaluationDecision::rankNo)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(40L, 1),
                        org.assertj.core.groups.Tuple.tuple(10L, 2),
                        org.assertj.core.groups.Tuple.tuple(20L, 3),
                        org.assertj.core.groups.Tuple.tuple(30L, 4));
    }

    @Test
    void noValidBidsResultsInFailureWithoutWinner() {
        EvaluationOutcome outcome = evaluator.evaluate(10_000, List.of(
                valid(2, 20_000, T),
                new OpeningCandidate(1, 101, null, false, "投标文件为空", T)));

        assertThat(outcome.winnerBidId()).isNull();
        assertThat(outcome.winnerSupplierOrgId()).isNull();
        assertThat(outcome.winningPriceCents()).isNull();
        assertThat(outcome.failureReason()).isEqualTo("无有效投标，项目流标");
        assertThat(outcome.decisions()).hasSize(2).allMatch(d -> !d.valid() && d.rankNo() == null);
    }
}
