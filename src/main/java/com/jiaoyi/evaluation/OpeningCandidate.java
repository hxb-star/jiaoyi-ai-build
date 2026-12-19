package com.jiaoyi.evaluation;

import java.time.Instant;

/**
 * 开标时捕获、提供给确定性评审器的业务事实。
 * payloadValid=false 表示该信封无法解密为合法的报价承诺。
 */
public record OpeningCandidate(
        long bidId,
        long supplierOrgId,
        Long priceCents,
        boolean payloadValid,
        String invalidReason,
        Instant submittedAt) {
}
