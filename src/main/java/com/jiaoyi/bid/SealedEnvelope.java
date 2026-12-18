package com.jiaoyi.bid;

/**
 * A sealed bid as held by the server before opening: only ciphertext and
 * the RSA-wrapped AES data key. Base64 strings use the standard alphabet.
 */
public record SealedEnvelope(
        String keyId,
        String wrappedKey,
        String iv,
        String ciphertext) {
}
