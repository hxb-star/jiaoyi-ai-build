package com.jiaoyi.expert;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

/** 专家评审排序纯函数：总分、报价、提交时间、投标 ID 的稳定优先级。 */
class ExpertScoreRankerTest {

    private static final Instant T0 = Instant.parse("2026-01-10T08:00:00Z");

    @Test
    void ranksByScoreThenPriceThenSubmittedAtThenBidId() {
        List<ExpertScoreRanker.Candidate> ranked = new ExpertScoreRanker().rank(List.of(
                new ExpertScoreRanker.Candidate(50, 5, 900000, T0.plusSeconds(5), 250),
                new ExpertScoreRanker.Candidate(40, 4, 800000, T0.plusSeconds(9), 260),
                new ExpertScoreRanker.Candidate(30, 3, 800000, T0.plusSeconds(7), 250),
                new ExpertScoreRanker.Candidate(20, 2, 800000, T0.plusSeconds(8), 250),
                new ExpertScoreRanker.Candidate(10, 1, 800000, T0.plusSeconds(8), 250)));

        assertThat(ranked).extracting(ExpertScoreRanker.Candidate::bidId)
                .containsExactly(40L, 30L, 10L, 20L, 50L);
    }

    @Test
    void emptyInputReturnsEmptyRanking() {
        assertThat(new ExpertScoreRanker().rank(List.of())).isEmpty();
    }
}
