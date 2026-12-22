package com.jiaoyi.bid;

/**
 * 解密并规范化后的投标明文结果。
 *
 * @param payload 校验并归一化后的投标业务内容
 * @param canonicalJson 根据校验后的字段重新生成的规范化 JSON
 */
public record ParsedBidPayload(BidPayload payload, String canonicalJson) {
}
