package com.jiaoyi.bid;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Plaintext business content of a sealed bid. It exists in server memory only
 * during opening/validation, then is disclosed in the opening record.
 */
public record BidPayload(long priceCents, Integer deliveryDays, String remark) {
}
