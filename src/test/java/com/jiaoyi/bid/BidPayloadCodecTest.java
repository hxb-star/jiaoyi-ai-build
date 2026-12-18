package com.jiaoyi.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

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

        assertThat(parsed.payload()).isEqualTo(new BidPayload(880_000L, 20, "含税含运费"));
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
}
