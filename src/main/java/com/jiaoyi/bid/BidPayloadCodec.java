package com.jiaoyi.bid;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class BidPayloadCodec {

    private static final Set<String> ALLOWED_FIELDS = Set.of("priceCents", "deliveryDays", "remark", "attachment");
    private static final Set<String> ALLOWED_ATTACHMENT_FIELDS = Set.of("id", "key", "iv");
    private final ObjectMapper objectMapper;

    public BidPayloadCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 对解密后的投标报价内容执行严格、无副作用的校验。只接受使用三个已知字段
     * 和可选 {@code attachment} 对象的 JSON 对象；输出 JSON 由校验后的值重新构建，
     * 绝不会直接回显不可信输入。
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
            BidAttachmentDescriptor attachment = parseAttachment(root.get("attachment"));
            BidPayload payload = new BidPayload(price, deliveryDays, remark, attachment);
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("priceCents", payload.priceCents());
            if (payload.deliveryDays() != null) {
                canonical.put("deliveryDays", payload.deliveryDays());
            }
            canonical.put("remark", payload.remark());
            if (attachment != null) {
                Map<String, Object> descriptor = new LinkedHashMap<>();
                descriptor.put("id", attachment.id());
                descriptor.put("key", attachment.key());
                descriptor.put("iv", attachment.iv());
                canonical.put("attachment", descriptor);
            }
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

    private BidAttachmentDescriptor parseAttachment(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull() || !node.isObject()) {
            throw new InvalidBidPayloadException("投标附件描述必须是对象");
        }
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            if (!ALLOWED_ATTACHMENT_FIELDS.contains(names.next())) {
                throw new InvalidBidPayloadException("投标附件描述包含未定义字段");
            }
        }
        JsonNode idNode = node.get("id");
        if (idNode == null || !idNode.isIntegralNumber() || !idNode.canConvertToLong()) {
            throw new InvalidBidPayloadException("投标附件 ID 必须是整数");
        }
        long id = idNode.longValue();
        if (id <= 0) {
            throw new InvalidBidPayloadException("投标附件 ID 必须为正整数");
        }
        String key = canonicalBase64(node.get("key"), 32, "投标附件密钥");
        String iv = canonicalBase64(node.get("iv"), 12, "投标附件初始化向量");
        return new BidAttachmentDescriptor(id, key, iv);
    }

    private static String canonicalBase64(JsonNode node, int expectedBytes, String label) {
        if (node == null || !node.isTextual()) {
            throw new InvalidBidPayloadException(label + "必须是 Base64 文本");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(node.textValue());
        } catch (IllegalArgumentException e) {
            throw new InvalidBidPayloadException(label + "不是合法的 Base64", e);
        }
        if (bytes.length != expectedBytes) {
            throw new InvalidBidPayloadException(label + "长度必须为 " + expectedBytes + " 字节");
        }
        return Base64.getEncoder().encodeToString(bytes);
    }
}
