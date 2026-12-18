package com.jiaoyi.lifecycle;

import java.time.Instant;

public record PublicitySummary(long lotId, String status, boolean transitioned, Instant publicityEndAt) {
}
