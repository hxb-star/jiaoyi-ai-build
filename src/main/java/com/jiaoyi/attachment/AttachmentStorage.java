package com.jiaoyi.attachment;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * 对象存储访问端口：业务层通过本接口签发上传/下载凭证并核对对象，
 * 默认实现使用 S3 兼容的 MinIO，不向业务层暴露具体 SDK 类型。
 */
public interface AttachmentStorage {

    /**
     * 为指定对象签发一个短暂有效的 PUT 上传凭证。
     *
     * @param objectKey 服务端生成的对象键
     * @param contentType 上传请求必须携带的 Content-Type
     * @param ttl 凭证有效期
     * @return 上传凭证与必须原样携带的请求头
     */
    UploadGrant presignPut(String objectKey, String contentType, Duration ttl);

    /**
     * 为指定对象签发一个短暂有效的 GET 下载凭证。
     *
     * @param objectKey 已存在的最终对象键
     * @param ttl 凭证有效期
     * @return 预签名下载地址
     */
    String presignGet(String objectKey, Duration ttl);

    /**
     * 查询对象是否存在及其字节长度。
     *
     * @param objectKey 对象键
     * @return 对象存在时返回大小，否则返回空
     */
    Optional<StoredObject> stat(String objectKey);

    /**
     * 在对象存储内部复制一个对象到新的最终键。
     *
     * @param sourceKey 源对象键
     * @param targetKey 目标对象键
     */
    void copy(String sourceKey, String targetKey);

    /**
     * 删除对象；用于清理暂存对象或已删除的招标文件。
     *
     * @param objectKey 对象键
     */
    void delete(String objectKey);

    /**
     * 预签名 PUT 的返回值。
     *
     * @param url 浏览器直接 PUT 的预签名地址
     * @param headers 浏览器必须原样携带的请求头
     */
    record UploadGrant(String url, Map<String, String> headers) {
    }

    /**
     * 对象元数据。
     *
     * @param sizeBytes 对象的实际字节长度
     */
    record StoredObject(long sizeBytes) {
    }
}
