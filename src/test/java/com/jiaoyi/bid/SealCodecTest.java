package com.jiaoyi.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class SealCodecTest {

    private final SealKeyService keys = new SealKeyService("unused-in-ephemeral-mode", true);
    private final SealCodec codec = new SealCodec(keys);
    private static final byte[] PLAINTEXT =
            "{\"priceCents\":888800,\"deliveryDays\":12,\"remark\":\"开标前绝对保密\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void envelopeRoundTripKeepsPlaintextHidden() {
        SealedEnvelope envelope = codec.encryptForClient(PLAINTEXT);
        SealedEnvelope normalized = codec.normalizeAndValidate(envelope);

        assertThat(normalized.keyId()).isEqualTo(keys.keyId()).hasSize(16);
        assertThat(normalized.ciphertext()).doesNotContain("888800").doesNotContain("绝对保密");
        assertThat(envelope.wrappedKey()).isNotEqualTo(Base64.getEncoder().encodeToString(PLAINTEXT));
        assertThat(codec.unseal(normalized)).isEqualTo(PLAINTEXT);
        assertThat(codec.ciphertextSha256(normalized)).hasSize(64);
    }

    @Test
    void tamperedCiphertextIsRejectedByAesGcm() {
        SealedEnvelope envelope = codec.normalizeAndValidate(codec.encryptForClient(PLAINTEXT));
        byte[] ciphertext = Base64.getDecoder().decode(envelope.ciphertext());
        ciphertext[ciphertext.length - 1] ^= 0x01;
        SealedEnvelope tampered = new SealedEnvelope(envelope.keyId(), envelope.wrappedKey(), envelope.iv(),
                Base64.getEncoder().encodeToString(ciphertext));

        assertThatThrownBy(() -> codec.unseal(tampered)).isInstanceOf(BidDecryptionException.class);
    }

    @Test
    void wrongCustodyKeyIsAnOperationalErrorNotAnInvalidBid() {
        SealCodec otherCustody = new SealCodec(new SealKeyService("unused", true));
        SealedEnvelope envelope = otherCustody.encryptForClient(PLAINTEXT);

        assertThatThrownBy(() -> codec.unseal(envelope)).isInstanceOf(SealKeyUnavailableException.class);
    }

    @Test
    void malformedOrOversizedEnvelopesAreRejectedAtSubmissionValidation() {
        SealedEnvelope good = codec.encryptForClient(PLAINTEXT);
        assertThatThrownBy(() -> codec.normalizeAndValidate(
                new SealedEnvelope("not-the-key", good.wrappedKey(), good.iv(), good.ciphertext())))
                .isInstanceOf(InvalidSealedEnvelopeException.class);
        assertThatThrownBy(() -> codec.normalizeAndValidate(
                new SealedEnvelope(good.keyId(), "!!!not-base64!!!", good.iv(), good.ciphertext())))
                .isInstanceOf(InvalidSealedEnvelopeException.class);
        assertThatThrownBy(() -> codec.normalizeAndValidate(
                new SealedEnvelope(good.keyId(), good.wrappedKey(), Base64.getEncoder().encodeToString(new byte[8]),
                        good.ciphertext())))
                .isInstanceOf(InvalidSealedEnvelopeException.class);
        byte[] tooLarge = new byte[SealCodec.MAX_CIPHERTEXT_BYTES + 1];
        assertThatThrownBy(() -> codec.normalizeAndValidate(
                new SealedEnvelope(good.keyId(), good.wrappedKey(), good.iv(),
                        Base64.getEncoder().encodeToString(tooLarge))))
                .isInstanceOf(InvalidSealedEnvelopeException.class);
    }
}
