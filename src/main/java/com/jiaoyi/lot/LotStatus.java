package com.jiaoyi.lot;

import java.util.EnumSet;
import java.util.Set;

/**
 * 标段生命周期。迁移必须由业务事务持有标段行锁后检查并执行，定时任务重试不能越过此矩阵。
 */
public enum LotStatus {
    DRAFT,
    PUBLISHED,
    OPENED,
    EVALUATED,
    PUBLICITY,
    AWARDED,
    ARCHIVED,
    FAILED;

    private static final Set<LotStatus> OPENING_DISCLOSED =
            EnumSet.of(OPENED, EVALUATED, PUBLICITY, AWARDED, ARCHIVED, FAILED);
    private static final Set<LotStatus> EVALUATION_DISCLOSED =
            EnumSet.of(EVALUATED, PUBLICITY, AWARDED, ARCHIVED, FAILED);
    private static final Set<LotStatus> AFTER_PUBLICITY =
            EnumSet.of(PUBLICITY, AWARDED, ARCHIVED);

    public boolean canTransitionTo(LotStatus next) {
        return switch (this) {
            case DRAFT -> next == PUBLISHED;
            case PUBLISHED -> next == OPENED;
            case OPENED -> next == EVALUATED || next == FAILED;
            case EVALUATED -> next == PUBLICITY;
            case PUBLICITY -> next == AWARDED;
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
