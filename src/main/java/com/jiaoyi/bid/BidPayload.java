package com.jiaoyi.bid;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 密封投标的明文业务内容。它仅在开标或校验期间存在于服务器内存中，
 * 随后会在开标记录中披露。
 */
public record BidPayload(long priceCents, Integer deliveryDays, String remark) {
}
