package com.jiaoyi.opening;

import java.time.Instant;

/**
 * 标段开标处理结果摘要，用于调用方判断是否发生状态迁移及查看开标统计。
 *
 * @param lotId 标段 ID
 * @param status 处理后的标段状态编码
 * @param transitioned 本次调用是否实际触发了开标状态迁移；幂等重试时为 false
 * @param openedAt 标段开标时间（UTC）
 * @param sealedBids 纳入开标记录的投标总数
 * @param decrypted 成功解密并解析的投标数
 * @param invalid 解密或载荷校验失败的投标数
 */
public record OpeningSummary(
        long lotId,
        String status,
        boolean transitioned,
        Instant openedAt,
        int sealedBids,
        int decrypted,
        int invalid) {
}
