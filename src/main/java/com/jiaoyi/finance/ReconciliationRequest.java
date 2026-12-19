package com.jiaoyi.finance;

import java.time.Instant;
import java.util.List;

/** 监管提交对账批次的请求体。 */
public record ReconciliationRequest(
        String channel,
        Instant asOf,
        List<ReconciliationLine> lines) {
}
