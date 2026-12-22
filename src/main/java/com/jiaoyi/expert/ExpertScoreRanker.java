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

    /**
     * 专家评标排序候选项，包含计算总分与打破并列所需的业务事实。
     *
     * @param bidId 投标记录 ID，作为最终并列排序键
     * @param supplierOrgId 投标供应商组织 ID
     * @param priceCents 投标报价（分）
     * @param submittedAt 对应投标版本的提交时间（UTC）
     * @param scoreSum 该投标获得的专家评分总和
     */
    public record Candidate(long bidId, long supplierOrgId, long priceCents, Instant submittedAt,
                            long scoreSum) {
    }
}
