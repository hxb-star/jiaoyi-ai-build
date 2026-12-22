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

    /**
     * 公开的密封投标公钥分发接口，匿名可访问（SecurityConfig.java:66 放行），用于让浏览器在提交投标前用当前 RSA 公钥做信封加密
     *
     * 私钥不随接口暴露，只存放在 app.seal.private-key-path 配置的 PEM 文件里（默认 .local/seal-key.pem），
     * 仅在开标时由 SealCodec.unseal 使用，把 wrappedKey 解出 AES 密钥再解密密文
     * @return
     */
    @GetMapping("/public-key")
    public PublicKeyResponse publicKey() {
        return new PublicKeyResponse(keys.keyId(), "RSA-OAEP-256", keys.publicKeyBase64(),
                "X.509 SubjectPublicKeyInfo", "v1");
    }
}
