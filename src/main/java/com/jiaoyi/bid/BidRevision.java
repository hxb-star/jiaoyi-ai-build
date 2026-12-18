package com.jiaoyi.bid;

import java.time.Instant;

public record BidRevision(
        long id,
        long bidId,
        long lotId,
        long supplierOrgId,
        int versionNo,
        String idempotencyKey,
        String requestFingerprint,
        String wrappedKey,
        String iv,
        String keyId,
        String ciphertext,
        String ciphertextSha256,
        Instant submittedAt) {

    public SealedEnvelope envelope() {
        return new SealedEnvelope(keyId, wrappedKey, iv, ciphertext);
    }
}
