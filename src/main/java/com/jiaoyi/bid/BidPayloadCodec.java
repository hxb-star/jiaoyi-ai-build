package com.jiaoyi.bid;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class BidPayloadCodec {

    private static final Set<String> ALLOWED_FIELDS = Set.of("priceCents", "deliveryDays", "remark");
    private final ObjectMapper objectMapper;

    public BidPayloadCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Strict, side-effect-free validation of a decrypted bid promise. Only JSON
     * object with the three known fields is accepted; output JSON is rebuilt from
     * the validated value, not echoed from untrusted input.
     */
    public ParsedBidPayload parseAndCanonicalize(byte[] plaintext) {
        if (plaintext == null || plaintext.length == 0) {
            throw new InvalidBidPayloadException("投标文件为空");
        }
        if (plaintext.length > SealCodec.MAX_PLAINTEXT_BYTES) {
            throw new InvalidBidPayloadException("投标文件超过大小限制");
        }
        try {
            JsonNode root = objectMapper.readTree(plaintext);
            if (root == null || !root.isObject()) {
                throw new InvalidBidPayloadException("投标报价文件必须是 JSON 对象");
            }
            Iterator<String> names = root.fieldNames();
            while (names.hasNext()) {
                String field = names.next();
                if (!ALLOWED_FIELDS.contains(field)) {
                    throw new InvalidBidPayloadException("报价文件包含未定义字段");
                }
            }
            JsonNode priceNode = root.get("priceCents");
            if (priceNode == null || !priceNode.isIntegralNumber() || !priceNode.canConvertToLong()) {
                throw new InvalidBidPayloadException("报价必须是以分为单位的整数");
            }
            long price = priceNode.longValue();
            if (price <= 0) {
                throw new InvalidBidPayloadException("报价必须大于 0");
            }
            Integer deliveryDays = null;
            JsonNode daysNode = root.get("deliveryDays");
            if (daysNode != null && !daysNode.isNull()) {
                if (!daysNode.isIntegralNumber() || !daysNode.canConvertToInt()) {
                    throw new InvalidBidPayloadException("交付期限必须是整数天数");
                }
                int days = daysNode.intValue();
                if (days < 1 || days > 3650) {
                    throw new InvalidBidPayloadException("交付期限必须在 1 到 3650 天之间");
                }
                deliveryDays = days;
            }
            String remark = "";
            JsonNode remarkNode = root.get("remark");
            if (remarkNode != null && !remarkNode.isNull()) {
                if (!remarkNode.isTextual()) {
                    throw new InvalidBidPayloadException("备注必须是文本");
                }
                remark = remarkNode.textValue();
                if (remark.length() > 500) {
                    throw new InvalidBidPayloadException("备注不能超过 500 个字符");
                }
            }
            BidPayload payload = new BidPayload(price, deliveryDays, remark);
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("priceCents", payload.priceCents());
            if (payload.deliveryDays() != null) {
                canonical.put("deliveryDays", payload.deliveryDays());
            }
            canonical.put("remark", payload.remark());
            return new ParsedBidPayload(payload, new String(
                    objectMapper.writeValueAsBytes(canonical), StandardCharsets.UTF_8));
        } catch (InvalidBidPayloadException e) {
            throw e;
        } catch (IOException e) {
            throw new InvalidBidPayloadException("投标文件不是合法的 JSON 报价文件", e);
        } catch (RuntimeException e) {
            throw new InvalidBidPayloadException("投标文件内容无法解析", e);
        }
    }
}
