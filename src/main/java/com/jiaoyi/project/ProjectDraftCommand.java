package com.jiaoyi.project;

import java.time.Instant;

/**
 * 创建或修改项目草稿的输入命令。
 *
 * @param name 项目名称（必填，去除首尾空白后 1～200 个字符）
 * @param description 项目概况（去除首尾空白后最多 2000 个字符，可为 null）
 * @param maxPriceCents 最高限价（分），必须大于 0
 * @param bidDeadline 投标截止时间（UTC），必须晚于当前时间
 * @param publicitySeconds 中标候选人公示时长（秒），取值范围为 1 秒到 365 天
 * @param evaluationRule 评审规则编码；为空时默认使用 LOWEST_PRICE_V1
 * @param bidBondCents 投标担保金额（分）；为空时按 0 处理，且不得超过最高限价
 */
public record ProjectDraftCommand(
        String name,
        String description,
        Long maxPriceCents,
        Instant bidDeadline,
        Long publicitySeconds,
        String evaluationRule,
        Long bidBondCents) {
}
