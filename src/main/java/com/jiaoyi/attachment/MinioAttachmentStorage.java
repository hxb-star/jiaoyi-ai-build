package com.jiaoyi.attachment;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.jiaoyi.common.ApiException;

import io.minio.CopyObjectArgs;
import io.minio.CopySource;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;

/**
 * 使用 MinIO Java SDK（S3 协议）实现附件对象存储端口。
 * 构造时不访问网络、不创建桶；桶由本地演示脚本提前创建。
 */
@Component
public class MinioAttachmentStorage implements AttachmentStorage {

    private final MinioClient client;
    private final String bucket;

    public MinioAttachmentStorage(
            @Value("${app.attachments.endpoint}") String endpoint,
            @Value("${app.attachments.region:us-east-1}") String region,
            @Value("${app.attachments.access-key}") String accessKey,
            @Value("${app.attachments.secret-key}") String secretKey,
            @Value("${app.attachments.bucket}") String bucket) {
        this.client = MinioClient.builder()
                .endpoint(endpoint)
                .region(region)
                .credentials(accessKey, secretKey)
                .build();
        this.bucket = bucket;
    }

    @Override
    public UploadGrant presignPut(String objectKey, String contentType, Duration ttl) {
        try {
            String url = client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.PUT)
                    .bucket(bucket)
                    .object(objectKey)
                    .expiry(seconds(ttl), TimeUnit.SECONDS)
                    .extraHeaders(Map.of("Content-Type", contentType))
                    .build());
            return new UploadGrant(url, Map.of("Content-Type", contentType));
        } catch (Exception e) {
            throw storageUnavailable(e);
        }
    }

    @Override
    public String presignGet(String objectKey, Duration ttl) {
        try {
            return client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucket)
                    .object(objectKey)
                    .expiry(seconds(ttl), TimeUnit.SECONDS)
                    .build());
        } catch (Exception e) {
            throw storageUnavailable(e);
        }
    }

    @Override
    public Optional<StoredObject> stat(String objectKey) {
        try {
            StatObjectResponse response = client.statObject(StatObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            return Optional.of(new StoredObject(response.size()));
        } catch (ErrorResponseException e) {
            if (e.response() != null && e.response().code() == 404) {
                return Optional.empty();
            }
            throw storageUnavailable(e);
        } catch (Exception e) {
            throw storageUnavailable(e);
        }
    }

    @Override
    public void copy(String sourceKey, String targetKey) {
        try {
            client.copyObject(CopyObjectArgs.builder()
                    .bucket(bucket)
                    .object(targetKey)
                    .source(CopySource.builder().bucket(bucket).object(sourceKey).build())
                    .build());
        } catch (Exception e) {
            throw storageUnavailable(e);
        }
    }

    @Override
    public void delete(String objectKey) {
        try {
            client.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
        } catch (Exception e) {
            throw storageUnavailable(e);
        }
    }

    private int seconds(Duration ttl) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, ttl.toSeconds()));
    }

    private ApiException storageUnavailable(Exception cause) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ATTACHMENT_STORAGE_UNAVAILABLE",
                "附件存储暂不可用，请稍后重试");
    }
}
