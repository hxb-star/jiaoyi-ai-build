package com.jiaoyi.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class ApiDtos {

    private ApiDtos() {
    }

    /**
     * 当前登录用户信息响应。
     *
     * @param id 用户 ID
     * @param username 登录用户名
     * @param displayName 用户显示名称
     * @param role 用户角色编码
     * @param orgId 所属组织 ID
     * @param orgName 所属组织名称
     */
    public record MeResponse(
            long id, String username, String displayName, String role, long orgId, String orgName) {
    }

    /**
     * 密封投标公钥信息响应。
     *
     * @param keyId 当前密封公钥的唯一标识
     * @param algorithm 密钥封装算法标识，当前为 RSA-OAEP-256
     * @param publicKey Base64 编码的 RSA 公钥
     * @param format 公钥编码格式，当前为 X.509 SubjectPublicKeyInfo
     * @param envelopeVersion 信封格式版本，当前为 v1
     */
    public record PublicKeyResponse(
            String keyId, String algorithm, String publicKey, String format, String envelopeVersion) {
    }

    /**
     * 创建或修改项目草稿的请求体。
     *
     * @param name 项目名称，不能为空且最多 200 个字符
     * @param description 项目概况，最多 2000 个字符，可为 null
     * @param maxPriceCents 最高限价（分），不能为空且必须大于 0
     * @param bidDeadline 投标截止时间（UTC），不能为空
     * @param publicitySeconds 公示时长（秒），不能为空，取值范围为 1～31536000 秒
     * @param evaluationRule 评审规则编码，最多 40 个字符；为空时使用默认规则
     * @param bidBondCents 投标担保金额（分），可为 null，不能为负数
     */
    public record ProjectDraftRequest(
            @NotBlank(message = "项目名称不能为空")
            @Size(max = 200, message = "项目名称不能超过 200 个字符")
            String name,
            @Size(max = 2000, message = "项目概况不能超过 2000 个字符")
            String description,
            @NotNull(message = "最高限价不能为空")
            @Positive(message = "最高限价必须大于 0（单位：分）")
            Long maxPriceCents,
            @NotNull(message = "投标截止时间不能为空")
            Instant bidDeadline,
            @NotNull(message = "公示期不能为空")
            @Min(value = 1, message = "公示期至少 1 秒")
            @Max(value = 31536000, message = "公示期不能超过 365 天")
            Long publicitySeconds,
            @Size(max = 40, message = "评审规则代码不能超过 40 个字符")
            String evaluationRule,
            @Min(value = 0, message = "投标担保金额不能为负数")
            Long bidBondCents) {
    }

    /**
     * 项目信息视图。
     *
     * @param id 项目 ID
     * @param projectNo 项目编号
     * @param regionCode 所属行政区划代码
     * @param name 项目名称
     * @param description 项目概况
     * @param purchaserOrgId 采购人组织 ID
     * @param purchaserOrgName 采购人组织名称
     * @param createdBy 创建人用户 ID
     * @param createdAt 创建时间（UTC）
     * @param updatedAt 最后更新时间（UTC）
     */
    public record ProjectInfo(
            long id, String projectNo, String regionCode, String name, String description,
            long purchaserOrgId, String purchaserOrgName, long createdBy, Instant createdAt, Instant updatedAt) {
    }

    /**
     * 标段详情视图，按调用者权限与标段生命周期控制字段可见性。
     *
     * @param id 标段 ID
     * @param projectId 所属项目 ID
     * @param lotNo 标段编号
     * @param name 标段名称
     * @param maxPriceCents 最高限价（分）
     * @param bidDeadline 投标截止时间（UTC）
     * @param publicitySeconds 公示时长（秒）
     * @param evaluationRule 评审规则编码
     * @param status 标段状态编码
     * @param publishedAt 发布时间（UTC）；未发布时为 null
     * @param openedAt 开标时间（UTC）；未开标时为 null
     * @param evaluatedAt 评审完成时间（UTC）；未完成评审时为 null
     * @param publicityEndAt 公示结束时间（UTC）；未进入公示时为 null
     * @param awardedAt 定标时间（UTC）；未定标时为 null
     * @param archivedAt 归档时间（UTC）；未归档时为 null
     * @param candidateBidId 中标候选人的投标记录 ID；候选人信息未公开时为 null
     * @param candidateSupplierOrgId 中标候选人的供应商组织 ID；候选人信息未公开时为 null
     * @param candidatePriceCents 中标候选人报价（分）；候选人信息未公开时为 null
     * @param awardedBidId 最终中标的投标记录 ID；未定标时为 null
     * @param awardedSupplierOrgId 最终中标的供应商组织 ID；未定标时为 null
     * @param awardPriceCents 最终中标价（分）；未定标时为 null
     * @param failureReason 流标或失败原因；非流标或失败状态时为 null
     * @param createdAt 标段创建时间（UTC）
     * @param updatedAt 最后更新时间（UTC）
     * @param manage 当前用户是否可以管理该标段
     * @param biddingOpen 服务端判定当前是否处于可投标窗口
     * @param awardable 服务端判定当前是否可以定标
     * @param bidBondCents 本标段要求的投标担保金额（分），未配置时为 0
     * @param blockingCaseCount 状态为 OPEN 或 UPHELD、正在阻断定标的案件数
     * @param expertScorerIds 评分专家用户 ID 列表；仅监管人员或本项目采购人可见，其余角色为空列表
     * @param expertReviewerUserId 复核专家用户 ID；仅监管人员或本项目采购人可见，其余角色为 null
     */
    public record LotInfo(
            long id, long projectId, String lotNo, String name, long maxPriceCents, Instant bidDeadline,
            long publicitySeconds, String evaluationRule, String status,
            Instant publishedAt, Instant openedAt, Instant evaluatedAt, Instant publicityEndAt,
            Instant awardedAt, Instant archivedAt,
            Long candidateBidId, Long candidateSupplierOrgId, Long candidatePriceCents,
            Long awardedBidId, Long awardedSupplierOrgId, Long awardPriceCents,
            String failureReason, Instant createdAt, Instant updatedAt,
            boolean manage, boolean biddingOpen, boolean awardable, long bidBondCents,
            int blockingCaseCount, List<Long> expertScorerIds, Long expertReviewerUserId) {
    }

    /**
     * 开标结果公开视图。
     *
     * @param bidId 投标记录 ID
     * @param supplierName 投标供应商名称
     * @param priceCents 开标报价（分）；开标无效时为 null
     * @param outcome 开标结果编码：DECRYPTED 或 INVALID
     * @param reason 开标无效原因；成功解密时为 null
     * @param openedAt 开标时间（UTC）
     */
    public record OpeningResultView(
            long bidId, String supplierName, Long priceCents, String outcome, String reason, Instant openedAt) {
    }

    /**
     * 评审结果公开视图。
     *
     * @param bidId 投标记录 ID
     * @param supplierName 投标供应商名称
     * @param outcome 评审结论编码：VALID 或 INVALID
     * @param priceCents 参与评审的报价（分）；无效时可为 null
     * @param reason 评审原因（无效、落选或专家评分汇总说明），可为 null
     * @param rankNo 有效投标的排名（从 1 开始）；无效时可为 null
     * @param evaluatedAt 评审完成时间（UTC）
     */
    public record EvaluationResultView(
            long bidId, String supplierName, String outcome, Long priceCents, String reason,
            Integer rankNo, Instant evaluatedAt) {
    }

    /**
     * 当前供应商自己的投标摘要视图。
     *
     * @param bidId 投标记录 ID
     * @param status 当前投标状态编码
     * @param currentVersion 当前最新投标版本号
     * @param ciphertextSha256 当前版本密文的 SHA-256 摘要
     * @param submittedAt 当前版本提交时间（UTC）
     */
    public record BidView(
            long bidId, String status, int currentVersion, String ciphertextSha256, Instant submittedAt) {
    }

    /**
     * 中标候选人公开视图。
     *
     * @param bidId 候选人投标记录 ID
     * @param supplierOrgId 候选人供应商组织 ID
     * @param supplierName 候选人供应商名称
     * @param priceCents 候选人报价（分）
     */
    public record WinnerView(long bidId, long supplierOrgId, String supplierName, long priceCents) {
    }

    /**
     * 标段归档信息视图。
     *
     * @param lotId 标段 ID
     * @param snapshotSha256 归档快照 JSON 的 SHA-256 摘要
     * @param auditHeadHash 归档时审计哈希链的链头哈希
     * @param createdAt 归档时间（UTC）
     */
    public record ArchiveView(
            long lotId, String snapshotSha256, String auditHeadHash, Instant createdAt) {
    }

    /**
     * 标段详情聚合响应，按调用者角色和标段生命周期裁剪可见数据。
     *
     * @param project 项目信息
     * @param lot 标段信息
     * @param openingResults 开标结果列表；尚未披露开标结果时为空列表
     * @param evaluationResults 评审结果列表；尚未披露评审结果时为空列表
     * @param myBid 当前供应商自己的投标摘要；非供应商或尚未提交时为 null
     * @param winner 中标候选人视图；候选人尚未公开或不存在时为 null
     * @param archive 归档信息；未归档或无归档记录时为 null
     */
    public record LotDetailResponse(
            ProjectInfo project, LotInfo lot, List<OpeningResultView> openingResults,
            List<EvaluationResultView> evaluationResults, BidView myBid, WinnerView winner, ArchiveView archive) {
    }

    /**
     * 标段列表行，供项目列表与工作台展示。
     *
     * @param lotId 标段 ID
     * @param projectId 所属项目 ID
     * @param projectNo 项目编号
     * @param name 项目名称
     * @param description 项目概况
     * @param status 标段状态编码
     * @param maxPriceCents 最高限价（分）
     * @param bidDeadline 投标截止时间（UTC）
     * @param openedAt 开标时间（UTC）；未开标时为 null
     * @param evaluatedAt 评审完成时间（UTC）；未完成评审时为 null
     * @param publicityEndAt 公示结束时间（UTC）；未进入公示时为 null
     * @param awardedAt 定标时间（UTC）；未定标时为 null
     * @param archivedAt 归档时间（UTC）；未归档时为 null
     * @param purchaserOrgName 采购人组织名称
     * @param winningPriceCents 对外公开的中标价（分）：已定标取中标价，仅公示阶段取候选人报价，尚未披露时为 null
     * @param manage 当前用户是否可以管理该标段
     */
    public record LotSummaryResponse(
            long lotId, long projectId, String projectNo, String name, String description, String status,
            long maxPriceCents, Instant bidDeadline, Instant openedAt, Instant evaluatedAt,
            Instant publicityEndAt, Instant awardedAt, Instant archivedAt,
            String purchaserOrgName, Long winningPriceCents, boolean manage) {
    }

    /**
     * 审计日志对外展示视图。
     *
     * @param seq 审计序号
     * @param occurredAt 事件发生时间（UTC）
     * @param actor 操作主体用户名；SYSTEM 表示系统自动操作
     * @param action 操作动作编码
     * @param entityType 关联实体类型
     * @param entityId 关联实体主键 ID
     * @param detailsJson 操作明细 JSON
     * @param prevHash 前一条审计记录的哈希
     * @param entryHash 本条审计记录的哈希
     */
    public record AuditEntryView(
            long seq, Instant occurredAt, String actor, String action, String entityType, long entityId,
            String detailsJson, String prevHash, String entryHash) {
    }

    /**
     * 审计链完整性校验响应。
     *
     * @param valid 是否全部校验通过
     * @param totalEntries 本次校验读取的审计记录条数
     * @param brokenAtSeq 首个校验失败的期望审计序号；校验通过时为 null
     * @param headHash 遍历校验累计得到的哈希；校验通过时为链头哈希，空链时为全零哈希
     */
    public record AuditVerifyResponse(boolean valid, long totalEntries, Long brokenAtSeq, String headHash) {
    }

    /**
     * 提交密封投标的请求体，字段均为标准 Base64 编码的信封内容。
     *
     * @param keyId 加密所用密钥标识，必须与服务端当前密封公钥一致
     * @param wrappedKey 经 RSA-OAEP 包装的 AES-256 数据密钥
     * @param iv AES-256-GCM 使用的 12 字节初始化向量
     * @param ciphertext AES-256-GCM 密文，含 16 字节认证标签
     * @param attachmentId 可选：要与本投标版本绑定的 READY 投标附件 ID
     */
    public record SealedEnvelopeRequest(String keyId, String wrappedKey, String iv, String ciphertext,
                                        Long attachmentId) {
    }

    /**
     * 密封投标提交回执响应。
     *
     * @param bidId 投标记录 ID
     * @param lotId 所属标段 ID
     * @param versionNo 本次提交生成的投标版本号
     * @param ciphertextSha256 密文原始字节的 SHA-256 摘要
     * @param submittedAt 服务器接收提交的时间（UTC）
     */
    public record BidReceiptResponse(
            long bidId, long lotId, int versionNo, String ciphertextSha256, Instant submittedAt) {
    }

    /**
     * 创建附件上传意图的请求体。
     *
     * @param kind 附件种类：TENDER 招标文件或 BID 投标文件
     * @param fileName 原始文件名，最多 255 个字符且不能含路径分隔符
     * @param contentType 原始 MIME 类型
     * @param sizeBytes 明文文件字节数，必须为正数且不超过上限
     * @param sha256 明文文件 SHA-256（64 位十六进制）
     */
    public record AttachmentUploadRequest(
            String kind, String fileName, String contentType, Long sizeBytes, String sha256) {
    }

    /**
     * 附件上传意图响应。
     *
     * @param id 附件 ID
     * @param status 附件状态编码，新创建时为 PENDING
     * @param uploadUrl 浏览器直接提交 multipart/form-data 的预签名地址
     * @param uploadFields 浏览器必须原样提交的表单字段
     * @param expiresAt 上传凭证过期时间（UTC）
     */
    public record AttachmentUploadResponse(
            long id, String status, String uploadUrl, Map<String, String> uploadFields, Instant expiresAt) {
    }

    /**
     * 附件元数据视图，不包含对象键、文件密钥或下载凭证。
     *
     * @param id 附件 ID
     * @param lotId 所属标段 ID
     * @param kind 附件种类编码
     * @param originalName 原始文件名
     * @param contentType 原始 MIME 类型
     * @param sizeBytes 明文文件字节数
     * @param sha256 明文文件 SHA-256
     * @param status 附件状态编码
     * @param bidRevisionId 绑定的投标版本 ID；未绑定为 null
     * @param supplierName 归属组织名称；招标文件时为单位名称
     * @param createdAt 创建时间（UTC）
     * @param completedAt 上传完成确认时间（UTC）
     * @param openedAt 开标校验成功时间（UTC）
     */
    public record AttachmentView(
            long id, long lotId, String kind, String originalName, String contentType, long sizeBytes,
            String sha256, String status, Long bidRevisionId, String supplierName,
            Instant createdAt, Instant completedAt, Instant openedAt) {
    }

    /**
     * 标段附件列表响应。
     *
     * @param tenderAttachments 当前用户可见的招标文件元数据
     * @param bidAttachments 当前用户可见的投标文件元数据
     * @param myBidAttachment 当前供应商当前投标版本的附件元数据，可为 null
     */
    public record LotAttachmentsResponse(
            List<AttachmentView> tenderAttachments, List<AttachmentView> bidAttachments,
            AttachmentView myBidAttachment) {
    }

    /**
     * 附件下载凭证响应。
     *
     * @param url 短时下载地址；投标文件指向密文对象
     * @param expiresAt 下载凭证过期时间（UTC）
     * @param fileName 下载时使用的原始文件名
     * @param contentType 原始 MIME 类型
     * @param sizeBytes 明文文件字节数
     * @param sha256 明文文件 SHA-256，供浏览器下载后校验
     * @param encrypted 是否为浏览器端 AES-GCM 密文
     * @param fileKey Base64 文件密钥；未加密或未开标时为 null
     * @param iv Base64 12 字节 GCM 初始化向量；未加密或未开标时为 null
     */
    public record AttachmentDownloadResponse(
            String url, Instant expiresAt, String fileName, String contentType, long sizeBytes, String sha256,
            boolean encrypted, String fileKey, String iv) {
    }
}
