package com.jiaoyi.lot;

import java.util.EnumSet;
import java.util.Set;

/**
 * 标段生命周期。迁移必须由业务事务持有标段行锁后检查并执行，定时任务重试不能越过此矩阵。
 */
public enum LotStatus {
    /** 草稿：标段创建后的初始状态，仅可编辑基本信息，尚未对外发布。 */
    DRAFT,
    /** 已发布：进入投标期，供应商可提交、替换或撤回投标，截止时间到达后进入开标。 */
    PUBLISHED,
    /** 已开标：截止后完成密封投标解密并生成开标记录，结果开始对外披露。 */
    OPENED,
    /** 专家评审中：开标结果已披露，但专家评分与复核尚未确认，评审结果与候选人不得公开。 */
    EXPERT_REVIEW,
    /** 已评审：已完成评审并产生评审结果；有中标候选人则进入公示，否则流标为 FAILED。 */
    EVALUATED,
    /** 公示中：中标候选人处于公示期，公示结束且期满后进入定标。 */
    PUBLICITY,
    /** 已定标：已确定中标人、中标价，中标结果生效。 */
    AWARDED,
    /** 已归档：全流程结束并生成归档快照，终态。 */
    ARCHIVED,
    /** 流标：无有效投标或评审未产生中标候选人，可继续归档。 */
    FAILED;

    /** 已披露开标结果的标段状态集合。 */
    private static final Set<LotStatus> OPENING_DISCLOSED =
            EnumSet.of(OPENED, EXPERT_REVIEW, EVALUATED, PUBLICITY, AWARDED, ARCHIVED, FAILED);
    /** 已披露评审结果的标段状态集合。 */
    private static final Set<LotStatus> EVALUATION_DISCLOSED =
            EnumSet.of(EVALUATED, PUBLICITY, AWARDED, ARCHIVED, FAILED);
    /** 可披露中标候选人的标段状态集合，即已进入公示及之后的状态。 */
    private static final Set<LotStatus> AFTER_PUBLICITY =
            EnumSet.of(PUBLICITY, AWARDED, ARCHIVED);

    /**
     * 箭头右边的 next == PUBLISHED 是一个布尔运算，它的结果就是该分支的返回值；
     * 箭头分支不会贯穿（fall-through），不需要写 break，每个分支只执行箭头后面的那一句。
     * 8 个枚举值全部列出，因此 switch 表达式是穷尽的（exhaustive），编译器不需要 default
     * @param next
     * @return
     */
    public boolean canTransitionTo(LotStatus next) {
        return switch (this) {
            case DRAFT -> next == PUBLISHED;
            case PUBLISHED -> next == OPENED;
            case OPENED -> next == EVALUATED || next == FAILED || next == EXPERT_REVIEW;
            case EXPERT_REVIEW -> next == EVALUATED || next == FAILED;
            case EVALUATED -> next == PUBLICITY;
            // 公示期出现“成立”的异议/投诉时，只允许终止采购进入流标，不能带病定标。
            case PUBLICITY -> next == AWARDED || next == FAILED;
            case AWARDED, FAILED -> next == ARCHIVED;
            case ARCHIVED -> false;
        };
    }

    /** 开标结果是否已可公开。 */
    public boolean hasOpeningDisclosure() {
        return OPENING_DISCLOSED.contains(this);
    }

    /** 评审结果是否已产生并可公开。 */
    public boolean hasEvaluationDisclosure() {
        return EVALUATION_DISCLOSED.contains(this);
    }

    /** 是否已经进入/完成公示（可披露中标候选人）。 */
    public boolean hasCandidateDisclosure() {
        return AFTER_PUBLICITY.contains(this);
    }
}
