package com.jiaoyi.finance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 担保通道回调的 HMAC-SHA256 签名工具；签名覆盖原始请求体而不是反序列化后的对象。 */
public final class FinanceSignature {

    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");

    private FinanceSignature() {
    }

    public static String sign(String secret, String timestamp, String channel, String eventId, String rawBody) {
        String material = timestamp + "\n" + channel + "\n" + eventId + "\n" + rawBody;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(material.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 不可用", e);
        }
    }

    public static boolean verify(String secret, String timestamp, String channel, String eventId,
                                 String rawBody, String signature) {
        if (secret == null || timestamp == null || channel == null || eventId == null
                || rawBody == null || signature == null || !HEX_64.matcher(signature).matches()) {
            return false;
        }
        String expected = sign(secret, timestamp, channel, eventId, rawBody);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }
}
