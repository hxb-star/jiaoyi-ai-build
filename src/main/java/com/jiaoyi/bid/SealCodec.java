package com.jiaoyi.bid;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.jiaoyi.common.Hashes;

/**
 * 与浏览器 WebCrypto API 兼容的信封加密：
 *   payload --AES-256-GCM（随机 12 字节 IV）--> ciphertext（WebCrypto 会附加认证标签）
 *   原始 AES 密钥 --RSA-OAEP(SHA-256, MGF1-SHA-256)--> wrappedKey
 * Java 默认的 OAEP MGF1 可能使用 SHA-1，因此这里始终显式指定参数。
 */
@Component
public class SealCodec {

    public static final int MAX_PLAINTEXT_BYTES = 64 * 1024;
    public static final int MAX_CIPHERTEXT_BYTES = MAX_PLAINTEXT_BYTES + 16;
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final String RSA_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final OAEPParameterSpec OAEP_SHA256 = new OAEPParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    private final SealKeyService keys;
    private final SecureRandom random = new SecureRandom();

    public SealCodec(SealKeyService keys) {
        this.keys = keys;
    }

    /** 校验结构，只解码一次并返回规范的 Base64；格式错误或超长的信封会被拒绝。 */
    public SealedEnvelope normalizeAndValidate(SealedEnvelope raw) {
        if (raw == null) {
            throw new InvalidSealedEnvelopeException("缺少密封投标信封");
        }
        if (raw.keyId() == null || raw.wrappedKey() == null || raw.iv() == null || raw.ciphertext() == null) {
            throw new InvalidSealedEnvelopeException("密封投标信封字段不完整");
        }
        if (!keys.keyId().equals(raw.keyId())) {
            throw new InvalidSealedEnvelopeException("密封公钥已更新，请刷新后重新加密投标文件");
        }
        byte[] wrapped = decode("wrappedKey", raw.wrappedKey());
        byte[] iv = decode("iv", raw.iv());
        byte[] ciphertext = decode("ciphertext", raw.ciphertext());
        if (wrapped.length < 128 || wrapped.length > 512) {
            throw new InvalidSealedEnvelopeException("wrappedKey 长度不合法");
        }
        if (iv.length != IV_BYTES) {
            throw new InvalidSealedEnvelopeException("iv 长度必须为 12 字节");
        }
        if (ciphertext.length < GCM_TAG_BITS / 8 || ciphertext.length > MAX_CIPHERTEXT_BYTES) {
            throw new InvalidSealedEnvelopeException("密封投标内容为空或超过大小限制");
        }
        return new SealedEnvelope(raw.keyId(),
                Base64.getEncoder().encodeToString(wrapped),
                Base64.getEncoder().encodeToString(iv),
                Base64.getEncoder().encodeToString(ciphertext));
    }

    public String ciphertextSha256(SealedEnvelope normalized) {
        return Hashes.sha256Hex(Base64.getDecoder().decode(normalized.ciphertext()));
    }

    /**
     * @throws SealKeyUnavailableException 如果已存储的信封需要使用另一个托管密钥
     * @throws BidDecryptionException 如果投标人的密文或 wrappedKey 已损坏或被篡改
     */
    public byte[] unseal(SealedEnvelope envelope) {
        if (!keys.keyId().equals(envelope.keyId())) {
            // 这属于系统或密钥轮换问题，而非投标人的错误：应向上传播异常并回滚整个开标。
            throw new SealKeyUnavailableException("投标信封 keyId 与当前开标密钥不一致，需恢复对应托管密钥");
        }
        try {
            byte[] wrapped = Base64.getDecoder().decode(envelope.wrappedKey());
            byte[] iv = Base64.getDecoder().decode(envelope.iv());
            byte[] ciphertext = Base64.getDecoder().decode(envelope.ciphertext());
            Cipher rsa = Cipher.getInstance(RSA_TRANSFORMATION);
            rsa.init(Cipher.DECRYPT_MODE, keys.privateKey(), OAEP_SHA256);
            byte[] rawKey = rsa.doFinal(wrapped);
            if (rawKey.length != 32) {
                throw new BidDecryptionException("投标文件数据密钥格式不正确");
            }
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(rawKey, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plaintext = aes.doFinal(ciphertext);
            // 用完立即擦除内存中的 AES 数据密钥
            Arrays.fill(rawKey, (byte) 0);
            if (plaintext.length > MAX_PLAINTEXT_BYTES) {
                throw new BidDecryptionException("投标文件明文超过大小限制");
            }
            return plaintext;
        } catch (BidDecryptionException e) {
            throw e;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new BidDecryptionException("密文校验失败（密文损坏、密钥不匹配或已被篡改）", e);
        }
    }

    /**
     * 供测试和 API 客户端使用的客户端辅助方法。浏览器侧执行等价的
     * WebCrypto 操作；此处绝不会把明文发送给服务端。
     */
    public SealedEnvelope encryptForClient(byte[] plaintext, RSAPublicKey publicKey, String keyId) {
        if (plaintext.length > MAX_PLAINTEXT_BYTES) {
            throw new IllegalArgumentException("投标文件明文超过大小限制");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
            keyGenerator.init(256);
            SecretKey dataKey = keyGenerator.generateKey();

            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, dataKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = aes.doFinal(plaintext);

            Cipher rsa = Cipher.getInstance(RSA_TRANSFORMATION);
            rsa.init(Cipher.ENCRYPT_MODE, publicKey, OAEP_SHA256);
            byte[] wrapped = rsa.doFinal(dataKey.getEncoded());

            Base64.Encoder b64 = Base64.getEncoder();
            return new SealedEnvelope(keyId, b64.encodeToString(wrapped), b64.encodeToString(iv),
                    b64.encodeToString(ciphertext));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("密封投标加密失败", e);
        }
    }

    public SealedEnvelope encryptForClient(byte[] plaintext) {
        return encryptForClient(plaintext, keys.publicKey(), keys.keyId());
    }

    private static byte[] decode(String field, String value) {
        if (value.isBlank()) {
            throw new InvalidSealedEnvelopeException(field + " 不能为空");
        }
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidSealedEnvelopeException(field + " 不是合法的 Base64");
        }
    }
}
