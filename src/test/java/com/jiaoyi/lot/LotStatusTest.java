package com.jiaoyi.lot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class LotStatusTest {

    @Test
    void onlyLegalTransitionsAreAllowed() {
        assertThat(allowedFrom(LotStatus.DRAFT)).containsExactlyInAnyOrder(LotStatus.PUBLISHED);
        assertThat(allowedFrom(LotStatus.PUBLISHED)).containsExactlyInAnyOrder(LotStatus.OPENED);
        assertThat(allowedFrom(LotStatus.OPENED)).containsExactlyInAnyOrder(
                LotStatus.EVALUATED, LotStatus.FAILED, LotStatus.EXPERT_REVIEW);
        assertThat(allowedFrom(LotStatus.EXPERT_REVIEW)).containsExactlyInAnyOrder(
                LotStatus.EVALUATED, LotStatus.FAILED);
        assertThat(allowedFrom(LotStatus.EVALUATED)).containsExactlyInAnyOrder(LotStatus.PUBLICITY);
        assertThat(allowedFrom(LotStatus.PUBLICITY)).containsExactlyInAnyOrder(
                LotStatus.AWARDED, LotStatus.FAILED);
        assertThat(allowedFrom(LotStatus.AWARDED)).containsExactlyInAnyOrder(LotStatus.ARCHIVED);
        assertThat(allowedFrom(LotStatus.FAILED)).containsExactlyInAnyOrder(LotStatus.ARCHIVED);
        assertThat(allowedFrom(LotStatus.ARCHIVED)).isEmpty();
    }

    @Test
    void prematureTransitionsAreForbidden() {
        assertThat(LotStatus.DRAFT.canTransitionTo(LotStatus.OPENED)).isFalse();
        assertThat(LotStatus.DRAFT.canTransitionTo(LotStatus.AWARDED)).isFalse();
        assertThat(LotStatus.PUBLISHED.canTransitionTo(LotStatus.EVALUATED)).isFalse();
        assertThat(LotStatus.PUBLISHED.canTransitionTo(LotStatus.AWARDED)).isFalse();
        assertThat(LotStatus.OPENED.canTransitionTo(LotStatus.PUBLICITY)).isFalse();
        assertThat(LotStatus.OPENED.canTransitionTo(LotStatus.ARCHIVED)).isFalse();
        assertThat(LotStatus.EVALUATED.canTransitionTo(LotStatus.AWARDED)).isFalse();
        assertThat(LotStatus.ARCHIVED.canTransitionTo(LotStatus.PUBLISHED)).isFalse();
    }

    @Test
    void disclosureFlagsFollowCommittedStages() {
        assertThat(LotStatus.PUBLISHED.hasOpeningDisclosure()).isFalse();
        assertThat(LotStatus.OPENED.hasOpeningDisclosure()).isTrue();
        assertThat(LotStatus.OPENED.hasEvaluationDisclosure()).isFalse();
        assertThat(LotStatus.EXPERT_REVIEW.hasOpeningDisclosure()).isTrue();
        assertThat(LotStatus.EXPERT_REVIEW.hasEvaluationDisclosure()).isFalse();
        assertThat(LotStatus.EVALUATED.hasEvaluationDisclosure()).isTrue();
        assertThat(LotStatus.EVALUATED.hasCandidateDisclosure()).isFalse();
        assertThat(LotStatus.PUBLICITY.hasCandidateDisclosure()).isTrue();
        assertThat(LotStatus.FAILED.hasEvaluationDisclosure()).isTrue();
        assertThat(LotStatus.ARCHIVED.hasOpeningDisclosure()).isTrue();
    }

    private static Set<LotStatus> allowedFrom(LotStatus from) {
        Set<LotStatus> allowed = EnumSet.noneOf(LotStatus.class);
        for (LotStatus to : LotStatus.values()) {
            if (from.canTransitionTo(to)) {
                allowed.add(to);
            }
        }
        return allowed;
    }
}
