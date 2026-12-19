package com.jiaoyi.project;

import java.time.Instant;

public record ProjectDraftCommand(
        String name,
        String description,
        Long maxPriceCents,
        Instant bidDeadline,
        Long publicitySeconds,
        String evaluationRule,
        Long bidBondCents) {
}
