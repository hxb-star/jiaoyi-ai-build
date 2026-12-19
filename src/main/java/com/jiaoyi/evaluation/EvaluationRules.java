package com.jiaoyi.evaluation;

/** 标段可冻结的评审规则代码常量。 */
public final class EvaluationRules {

    /** 最低价自动评审，第一阶段已有规则。 */
    public static final String LOWEST_PRICE_V1 = LowestPriceEvaluator.RULE_CODE;
    /** 专家独立评分、复核确认后按总分排名。 */
    public static final String EXPERT_SCORE_V1 = "EXPERT_SCORE_V1";
    /** 专家评分前必须配置的评分专家人数。 */
    public static final int EXPERT_SCORER_COUNT = 3;

    private EvaluationRules() {
    }

    public static boolean isSupported(String ruleCode) {
        return LOWEST_PRICE_V1.equals(ruleCode) || EXPERT_SCORE_V1.equals(ruleCode);
    }
}
