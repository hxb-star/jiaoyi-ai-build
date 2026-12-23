package com.jiaoyi.support;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.jiaoyi.attachment.AttachmentStorage;

/**
 * 测试用内存对象存储替身：保留上传、复制、删除的真实对象字节与长度语义，
 * 并记录每次签发预签名 POST 时绑定的内容类型与精确长度范围。
 */
public class InMemoryAttachmentStorage implements AttachmentStorage {

    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Map<String, UploadPolicy> uploadPolicies = new ConcurrentHashMap<>();

    @Override
    public UploadGrant presignPost(String objectKey, String contentType, long contentLengthBytes, Duration ttl) {
        uploadPolicies.put(objectKey, new UploadPolicy(contentType, contentLengthBytes));
        return new UploadGrant("http://memory-storage/upload/" + objectKey, Map.of(
                "key", objectKey,
                "Content-Type", contentType,
                "policy", "memory-policy-" + objectKey));
    }

    @Override
    public String presignGet(String objectKey, Duration ttl) {
        return "http://memory-storage/download/" + objectKey;
    }

    @Override
    public Optional<StoredObject> stat(String objectKey) {
        byte[] bytes = objects.get(objectKey);
        return bytes == null ? Optional.empty() : Optional.of(new StoredObject(bytes.length));
    }

    @Override
    public void copy(String sourceKey, String targetKey) {
        byte[] bytes = objects.get(sourceKey);
        if (bytes == null) {
            throw new IllegalStateException("测试替身源对象不存在: " + sourceKey);
        }
        objects.put(targetKey, bytes.clone());
    }

    @Override
    public void delete(String objectKey) {
        objects.remove(objectKey);
    }

    /** 模拟浏览器直传完成：写入指定对象键的字节。 */
    public void put(String objectKey, byte[] bytes) {
        objects.put(objectKey, bytes.clone());
    }

    /** 读取指定对象字节；不存在返回 null。 */
    public byte[] get(String objectKey) {
        byte[] bytes = objects.get(objectKey);
        return bytes == null ? null : bytes.clone();
    }

    /** 读取指定对象键的预签名上传策略；未签发返回 null。 */
    public UploadPolicy uploadPolicy(String objectKey) {
        return uploadPolicies.get(objectKey);
    }

    /** 清理全部测试对象与上传策略。 */
    public void clear() {
        objects.clear();
        uploadPolicies.clear();
    }

    /**
     * 预签名 POST 策略中绑定的上传约束。
     *
     * @param contentType 上传对象的内容类型
     * @param contentLengthBytes 策略允许的精确内容长度
     */
    public record UploadPolicy(String contentType, long contentLengthBytes) {
    }
}
