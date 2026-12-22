package com.jiaoyi.finance;

import java.time.Instant;
import java.util.List;

/**
 * 监管提交对账批次的请求体。
 *
 * @param channel 对账通道编码：PAY 或 BANK
 * @param asOf 对账基准时间（UTC）；为空时使用服务器当前时间
 * @param lines 外部通道提交的对账明细列表；为空时按空列表处理
 */
public record ReconciliationRequest(
        String channel,
        Instant asOf,
        List<ReconciliationLine> lines) {
}
