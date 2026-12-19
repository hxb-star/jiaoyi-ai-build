package com.jiaoyi.expert;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

/** 专家评标纯排序函数：总分降序、报价升序、提交时间升序、投标 ID 升序。 */
@Component
public class ExpertScoreRanker {

    public List<Candidate> rank(List<Candidate> candidates) {
        List<Candidate> ranked = new ArrayList<>(candidates);
        ranked.sort(Comparator
                .comparingLong(Candidate::scoreSum).reversed()
                .thenComparingLong(Candidate::priceCents)
                .thenComparing(Candidate::submittedAt)
                .thenComparingLong(Candidate::bidId));
        return ranked;
    }

    public record Candidate(long bidId, long supplierOrgId, long priceCents, Instant submittedAt,
                            long scoreSum) {
    }
}
