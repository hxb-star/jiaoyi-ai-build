package com.jiaoyi.bid;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.jiaoyi.common.Hashes;

/**
 * Demo key custody: an RSA-2048 key pair whose private half lives outside the
 * database, in a PEM file configured by app.seal.private-key-path (or ephemeral
 * in tests). The public half is safe to publish; the private half is only used
 * by SealCodec during opening.
 *
 * PRODUCTION LIMITATION: a malicious platform operator who can read both the
 * application host and bid rows can still decrypt early. Regulated deployments
 * must replace this with an independent custodian / HSM / threshold key release
 * whose policy enforces the opening time outside this application.
 */
@Service
public class SealKeyService {

    private static final Logger log = LoggerFactory.getLogger(SealKeyService.class);

    private final RSAPublicKey publicKey;
    private final RSAPrivateKey privateKey;
    private final String keyId;
    private final String publicKeyBase64;

    public SealKeyService(
            @Value("${app.seal.private-key-path:.local/seal-key.pem}") String privateKeyPath,
            @Value("${app.seal.generate-ephemeral:false}") boolean ephemeral) {
        KeyPair pair = ephemeral ? generate() : loadOrGenerate(Paths.get(privateKeyPath));
        this.publicKey = (RSAPublicKey) pair.getPublic();
        this.privateKey = (RSAPrivateKey) pair.getPrivate();
        this.keyId = Hashes.sha256Hex(publicKey.getEncoded()).substring(0, 16);
        this.publicKeyBase64 = Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    public String keyId() {
        return keyId;
    }

    public String publicKeyBase64() {
        return publicKeyBase64;
    }

    RSAPublicKey publicKey() {
        return publicKey;
    }

    RSAPrivateKey privateKey() {
        return privateKey;
    }

    private static KeyPair loadOrGenerate(Path path) {
        try {
            if (Files.exists(path)) {
                return load(path);
            }
            KeyPair pair = generate();
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            String pem = "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded())
                    + "\n-----END PRIVATE KEY-----\n";
            Files.writeString(path, pem, StandardCharsets.US_ASCII);
            log.info("已生成本地演示密封密钥：{}（该文件已被 .gitignore 忽略，禁止用于生产）", path.toAbsolutePath());
            return pair;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("无法加载或生成密封密钥", e);
        }
    }

    private static KeyPair load(Path path) throws IOException, GeneralSecurityException {
        String pem = Files.readString(path, StandardCharsets.US_ASCII);
        String stripped = pem
                .replaceAll("-----BEGIN [^-]+-----", "")
                .replaceAll("-----END [^-]+-----", "")
                .replaceAll("\\s", "");
        byte[] pkcs8 = Base64.getDecoder().decode(stripped);
        KeyFactory factory = KeyFactory.getInstance("RSA");
        RSAPrivateKey privateKey = (RSAPrivateKey) factory.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        if (!(privateKey instanceof RSAPrivateCrtKey crt)) {
            throw new GeneralSecurityException("密封私钥必须为 RSA CRT PKCS#8 格式");
        }
        RSAPublicKey publicKey = (RSAPublicKey) factory.generatePublic(
                new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        return new KeyPair(publicKey, privateKey);
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("无法生成 RSA 密钥", e);
        }
    }
}
