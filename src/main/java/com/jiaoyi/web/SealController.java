package com.jiaoyi.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.bid.SealKeyService;
import com.jiaoyi.web.ApiDtos.PublicKeyResponse;

@RestController
@RequestMapping("/api/seal")
public class SealController {

    private final SealKeyService keys;

    public SealController(SealKeyService keys) {
        this.keys = keys;
    }

    @GetMapping("/public-key")
    public PublicKeyResponse publicKey() {
        return new PublicKeyResponse(keys.keyId(), "RSA-OAEP-256", keys.publicKeyBase64(),
                "X.509 SubjectPublicKeyInfo", "v1");
    }
}
