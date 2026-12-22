package com.jiaoyi.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class BidPayloadCodecTest {

    private final BidPayloadCodec codec = new BidPayloadCodec(new ObjectMapper());

    private ParsedBidPayload parse(String json) {
        return codec.parseAndCanonicalize(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void validPayloadIsNormalizedIntoItsThreeFieldContract() {
        ParsedBidPayload parsed = parse("{\"remark\":\"含税含运费\",\"priceCents\":880000,\"deliveryDays\":20}");

        assertThat(parsed.payload()).isEqualTo(new BidPayload(880_000L, 20, "含税含运费", null));
        assertThat(parsed.canonicalJson()).isEqualTo(
                "{\"priceCents\":880000,\"deliveryDays\":20,\"remark\":\"含税含运费\"}");
        assertThat(parse("{\"priceCents\":10}").payload().remark()).isEmpty();
        assertThat(parse("{\"priceCents\":10}").payload().deliveryDays()).isNull();
    }

    @Test
    void unknownFieldsFractionalOrMissingPricesAndNonObjectAreRejected() {
        assertThatThrownBy(() -> parse("{\"priceCents\":10,\"extra\":1}"))
                .isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"priceCents\":10.5}"))
                .isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"remark\":\"no price\"}"))
                .isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("[]")).isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("not-json")).isInstanceOf(InvalidBidPayloadException.class);
    }

    @Test
    void priceAndDeliveryAndRemarkBoundsAreEnforcedAfterDecryption() {
        assertThatThrownBy(() -> parse("{\"priceCents\":0}")).isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"priceCents\":-1}")).isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"priceCents\":100,\"deliveryDays\":0}"))
                .isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"priceCents\":100,\"deliveryDays\":3651}"))
                .isInstanceOf(InvalidBidPayloadException.class);
        assertThatThrownBy(() -> parse("{\"priceCents\":100,\"remark\":\"" + "长".repeat(501) + "\"}"))
                .isInstanceOf(InvalidBidPayloadException.class);
    }

    @Test
    void acceptsAttachmentDescriptorAndCanonicalizesBase64() {
        byte[] key = fullyFilled(32, (byte) 7);
        byte[] iv = fullyFilled(12, (byte) 3);
        String keyBase64 = Base64.getEncoder().encodeToString(key);
        String ivBase64 = Base64.getEncoder().encodeToString(iv);
        ParsedBidPayload parsed = parse("{\"priceCents\":880000,\"remark\":\"\",\"attachment\":"
                + "{\"id\":42,\"key\":\"" + keyBase64 + "\",\"iv\":\"" + ivBase64 + "\"}}");

        assertThat(parsed.payload().attachment()).isNotNull();
        assertThat(parsed.payload().attachment().id()).isEqualTo(42L);
        assertThat(parsed.payload().attachment().key()).isEqualTo(keyBase64);
        assertThat(parsed.payload().attachment().iv()).isEqualTo(ivBase64);
        assertThat(parsed.canonicalJson()).isEqualTo("{\"priceCents\":880000,\"remark\":\"\","
                + "\"attachment\":{\"id\":42,\"key\":\"" + keyBase64 + "\",\"iv\":\"" + ivBase64 + "\"}}");
        assertThat(parse("{\"priceCents\":10}").canonicalJson()).doesNotContain("attachment");
    }

    @Test
    void rejectsInvalidAttachmentDescriptor() {
        String key32 = Base64.getEncoder().encodeToString(fullyFilled(32, (byte) 1));
        String key31 = Base64.getEncoder().encodeToString(fullyFilled(31, (byte) 1));
        String key33 = Base64.getEncoder().encodeToString(fullyFilled(33, (byte) 1));
        String iv12 = Base64.getEncoder().encodeToString(fullyFilled(12, (byte) 2));
        String iv11 = Base64.getEncoder().encodeToString(fullyFilled(11, (byte) 2));

        for (String attachment : new String[] {
                "{\"id\":0,\"key\":\"" + key32 + "\",\"iv\":\"" + iv12 + "\"}",
                "{\"id\":42,\"key\":\"" + key31 + "\",\"iv\":\"" + iv12 + "\"}",
                "{\"id\":42,\"key\":\"" + key33 + "\",\"iv\":\"" + iv12 + "\"}",
                "{\"id\":42,\"key\":\"" + key32 + "\",\"iv\":\"" + iv11 + "\"}",
                "{\"id\":42,\"key\":\"" + key32 + "\",\"iv\":\"" + iv12 + "\",\"extra\":1}",
                "42",
                "[]",
                "null"
        }) {
            assertThatThrownBy(() -> parse("{\"priceCents\":10,\"attachment\":" + attachment + "}"))
                    .as("非法附件描述应被拒绝: %s", attachment)
                    .isInstanceOf(InvalidBidPayloadException.class);
        }
    }

    private static byte[] fullyFilled(int length, byte value) {
        byte[] bytes = new byte[length];
        java.util.Arrays.fill(bytes, value);
        return bytes;
    }
}
