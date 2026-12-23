package com.jiaoyi.attachment;

import java.time.Instant;

/**
 * 附件元数据领域对象；文件字节保存在 MinIO 中，本对象不承载文件内容。
 *
 * @param id 附件主键 ID
 * @param lotId 所属标段 ID
 * @param kind 附件种类：招标文件或投标文件
 * @param ownerOrgId 附件归属组织：招标文件为采购人组织，投标文件为供应商组织
 * @param uploadedBy 发起上传的用户 ID
 * @param originalName 上传时的原始文件名，只用于展示和下载
 * @param contentType 原始 MIME 类型
 * @param sizeBytes 明文文件字节数，必须大于 0 且不超过配置上限
 * @param sha256 客户端计算的明文文件 SHA-256（小写十六进制）
 * @param objectKey 当前对象键：PENDING 时为暂存键，READY 及之后为最终键
 * @param status 当前附件状态
 * @param bidRevisionId 绑定的投标版本 ID；仅 BID 且提交后非空
 * @param fileKey 开标后写入的 Base64 AES-256 文件密钥；开标前为 null
 * @param fileIv 开标后写入的 Base64 12 字节 GCM IV；开标前为 null
 * @param createdAt 创建时间（UTC）
 * @param completedAt 上传完成确认时间（UTC）；未完成为 null
 * @param openedAt 开标解密并校验成功的时间（UTC）；未开标为 null
 */
public record Attachment(
        long id,
        long lotId,
        AttachmentKind kind,
        long ownerOrgId,
        long uploadedBy,
        String originalName,
        String contentType,
        long sizeBytes,
        String sha256,
        String objectKey,
        AttachmentStatus status,
        Long bidRevisionId,
        String fileKey,
        String fileIv,
        Instant createdAt,
        Instant completedAt,
        Instant openedAt) {
}
