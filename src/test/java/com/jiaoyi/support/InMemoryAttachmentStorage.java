package com.jiaoyi.support;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.jiaoyi.attachment.AttachmentStorage;

/**
 * 测试用内存对象存储替身：保留上传、复制、删除的真实对象字节与长度语义。
 */
public class InMemoryAttachmentStorage implements AttachmentStorage {

    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    @Override
    public UploadGrant presignPut(String objectKey, String contentType, Duration ttl) {
        return new UploadGrant("http://memory-storage/upload/" + objectKey,
                Map.of("Content-Type", contentType));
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

    /** 清理全部测试对象。 */
    public void clear() {
        objects.clear();
    }
}
