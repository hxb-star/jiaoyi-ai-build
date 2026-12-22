package com.jiaoyi.lifecycle;

import java.time.Instant;

/**
 * 标段开始公示的处理结果摘要。
 *
 * @param lotId 标段 ID
 * @param status 处理后的标段状态编码
 * @param transitioned 本次调用是否实际触发了状态迁移；幂等重试时为 false
 * @param publicityEndAt 公示结束时间（UTC）；标段流标或未进入公示时为 null
 */
public record PublicitySummary(long lotId, String status, boolean transitioned, Instant publicityEndAt) {
}
