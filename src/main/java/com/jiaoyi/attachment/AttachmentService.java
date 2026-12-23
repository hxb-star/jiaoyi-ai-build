package com.jiaoyi.attachment;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.RateLimitExceededException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;
import com.jiaoyi.ratelimit.RateLimiter;

/**
 * 附件业务服务：上传意图、对象确认、权限、短时下载凭证与审计。
 * 投标文件的绑定、开标披露与解密凭证在后续任务中扩展本服务。
 */
@Service
public class AttachmentService {

    private static final int MAX_TENDER_FILES = 10;
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final Map<String, Set<String>> ALLOWED_TYPES = Map.of(
            "pdf", Set.of("application/pdf"),
            "docx", Set.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            "xlsx", Set.of("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            "zip", Set.of("application/zip", "application/x-zip-compressed"),
            "png", Set.of("image/png"),
            "jpg", Set.of("image/jpeg"),
            "jpeg", Set.of("image/jpeg"));

    private final AttachmentRepository attachments;
    private final LotRepository lots;
    private final ProjectRepository projects;
    private final BidRepository bids;
    private final LotExtensionRepository extensions;
    private final AttachmentStorage storage;
    private final AuditService audit;
    private final TimeSource timeSource;
    private final RateLimiter rateLimiter;
    private final long presignTtlSeconds;
    private final long maxFileBytes;
    private final int uploadIntentPerMinute;
    private final int completePerMinute;
    private final int maxPendingBidsPerLot;

    public AttachmentService(AttachmentRepository attachments, LotRepository lots, ProjectRepository projects,
                             BidRepository bids, LotExtensionRepository extensions,
                             AttachmentStorage storage, AuditService audit, TimeSource timeSource,
                             RateLimiter rateLimiter,
                             @Value("${app.attachments.presign-ttl-seconds:300}") long presignTtlSeconds,
                             @Value("${app.attachments.max-file-bytes:104857600}") long maxFileBytes,
                             @Value("${app.rate-limit.upload-intent-per-minute:20}") int uploadIntentPerMinute,
                             @Value("${app.rate-limit.complete-per-minute:60}") int completePerMinute,
                             @Value("${app.attachments.max-pending-bids-per-lot:3}") int maxPendingBidsPerLot) {
        this.attachments = attachments;
        this.lots = lots;
        this.projects = projects;
        this.bids = bids;
        this.extensions = extensions;
        this.storage = storage;
        this.audit = audit;
        this.timeSource = timeSource;
        this.rateLimiter = rateLimiter;
        this.presignTtlSeconds = presignTtlSeconds;
        this.maxFileBytes = maxFileBytes;
        this.uploadIntentPerMinute = uploadIntentPerMinute;
        this.completePerMinute = completePerMinute;
        this.maxPendingBidsPerLot = maxPendingBidsPerLot;
    }

    /**
     * 创建附件上传意图并签发预签名 PUT 凭证。
     *
     * @param lotId 标段 ID
     * @param actor 当前登录用户
     * @param rawKind 附件种类编码 TENDER/BID
     * @param fileName 原始文件名
     * @param contentType 原始 MIME 类型
     * @param sizeBytes 明文文件字节数
     * @param sha256 是上传方在浏览器端对明文文件算出的 SHA-256 摘要（64 位十六进制字符串），
     *               作为创建上传意图时提交的参数，用来标识“这个附件应该是什么内容”,
     *               下载接口（DownloadIntent / AttachmentController）把它一并返回，
     *               注释写明“供浏览器下载后校验”——下载方拿到文件后自己重算哈希对比，确认文件没被改动
     * @return 已创建的上传意图
     */
    @Transactional
    public UploadIntent createUpload(long lotId, CurrentUser actor, String rawKind, String fileName,
                                     String contentType, Long sizeBytes, String sha256) {
        AttachmentKind kind;
        try {
            kind = AttachmentKind.valueOf(rawKind == null ? "" : rawKind.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("ATTACHMENT_KIND_INVALID", "附件种类不合法");
        }
        acquireRateLimit("jiaoyi:ratelimit:attachment-upload:user:" + actor.id(),
                uploadIntentPerMinute, "申请附件上传");
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (kind == AttachmentKind.TENDER) {
            ProjectAccess.requirePurchaserOwner(actor, project);
            if (lot.status() != LotStatus.DRAFT) {
                throw ApiException.conflict("ATTACHMENT_DRAFT_ONLY", "招标文件只能在标段草稿期上传或删除");
            }
        } else {
            if (actor.role() != Role.SUPPLIER) {
                throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以上传投标附件");
            }
            if (lot.status() != LotStatus.PUBLISHED || !now.isBefore(lot.bidDeadline())) {
                throw ApiException.conflict("BIDDING_CLOSED", "投标已截止或标段不在投标期，不能上传投标附件");
            }
        }
        ValidFile valid = validateFile(fileName, contentType, sizeBytes, sha256);
        if (kind == AttachmentKind.TENDER && attachments.countTenderActive(lotId) >= MAX_TENDER_FILES) {
            throw ApiException.conflict("ATTACHMENT_LIMIT_EXCEEDED", "每个标段最多上传 10 个招标文件");
        }
        if (kind == AttachmentKind.BID
                && attachments.countPendingBidByOwner(lotId, actor.orgId()) >= maxPendingBidsPerLot) {
            throw ApiException.conflict("ATTACHMENT_PENDING_LIMIT_EXCEEDED",
                    "每个供应商在该标段最多保留 " + maxPendingBidsPerLot + " 个未确认的投标附件");
        }
        /**
         * stagingKey 是上传暂存区中的对象键
         * storage.presignPut(stagingKey, ...) 签发给浏览器的 PUT 地址也指向这个键。浏览器直接把文件上传到 MinIO 的这个位置
         * 确认上传时迁出（L168-185）：completeUpload 调用 storage.stat(current.objectKey()) 找到这个暂存对象，
         * 核对它的大小，然后 storage.copy 把它复制到最终键
         */
        String stagingKey = "staging/" + UUID.randomUUID();
        long id = attachments.insertPending(lotId, kind, actor.orgId(), actor.id(),
                valid.fileName(), valid.contentType(), valid.sizeBytes(), valid.sha256(), stagingKey, now);
        Attachment created = attachments.findById(id).orElseThrow();
        Duration ttl = Duration.ofSeconds(presignTtlSeconds);
        String uploadContentType = kind == AttachmentKind.TENDER
                ? valid.contentType() : "application/octet-stream";
        // 投标文件直传的是 GCM 密文，实际对象长度比明文多 16 字节认证标签。
        long expectedObjectBytes = kind == AttachmentKind.TENDER
                ? valid.sizeBytes() : valid.sizeBytes() + 16L;
        AttachmentStorage.UploadGrant grant = storage.presignPost(
                stagingKey, uploadContentType, expectedObjectBytes, ttl);
        return new UploadIntent(created, grant.url(), grant.fields(), now.plus(ttl));
    }

    /**
     * 确认对象已上传完成：核对对象长度，复制到最终键并把附件标记为 READY。
     * 在合法的状态窗口内重复调用会返回已经完成的附件。
     *
     * @param attachmentId 附件 ID
     * @param actor 当前登录用户
     * @return 完成后的附件
     */
    @Transactional
    public Attachment completeUpload(long attachmentId, CurrentUser actor) {
        acquireRateLimit("jiaoyi:ratelimit:attachment-complete:user:" + actor.id(),
                completePerMinute, "确认附件上传");
        Attachment current = attachments.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在"));
        TenderLot lot = lots.findById(current.lotId())
                .orElseThrow(() -> new IllegalStateException("附件所属标段不存在: " + current.lotId()));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (current.kind() == AttachmentKind.TENDER) {
            requireTenderOwner(actor, current);
            if (lot.status() != LotStatus.DRAFT) {
                throw ApiException.conflict("ATTACHMENT_DRAFT_ONLY", "招标文件只能在标段草稿期上传或删除");
            }
        } else {
            requireBidOwner(actor, current);
            if (lot.status() != LotStatus.PUBLISHED || !now.isBefore(lot.bidDeadline())) {
                throw ApiException.conflict("BIDDING_CLOSED", "投标已截止或标段不在投标期，不能确认投标附件");
            }
        }
        if (current.status() == AttachmentStatus.READY) {
            return current;
        }
        if (current.status() != AttachmentStatus.PENDING) {
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "当前附件状态不能确认上传");
        }

        Optional<AttachmentStorage.StoredObject> stored = storage.stat(current.objectKey());
        if (stored.isEmpty()) {
            throw ApiException.conflict("ATTACHMENT_UPLOAD_MISSING", "附件尚未上传完成");
        }
        long expectedSize = current.kind() == AttachmentKind.TENDER
                ? current.sizeBytes() : current.sizeBytes() + 16L;
        if (stored.get().sizeBytes() != expectedSize) {
            throw ApiException.conflict("ATTACHMENT_SIZE_MISMATCH", "附件实际大小与声明不一致");
        }
        String folder = current.kind() == AttachmentKind.TENDER ? "tender" : "bid";
        String finalKey = "attachments/" + folder + "/" + current.lotId() + "/"
                + UUID.randomUUID().toString().replace("-", "");
        storage.copy(current.objectKey(), finalKey);
        try {
            storage.delete(current.objectKey());
        } catch (RuntimeException ignored) {
            // 暂存对象清理失败只留下孤儿对象，不影响已确认的最终对象。
        }

        // 外部存储操作完成后再锁行复核：绝不能在持有标段锁时等待 MinIO。
        TenderLot lockedLot = lots.findByIdForUpdate(current.lotId())
                .orElseThrow(() -> new IllegalStateException("附件所属标段不存在: " + current.lotId()));
        Instant lockedNow = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        boolean stateAllowed = current.kind() == AttachmentKind.TENDER
                ? lockedLot.status() == LotStatus.DRAFT
                : lockedLot.status() == LotStatus.PUBLISHED && lockedNow.isBefore(lockedLot.bidDeadline());
        if (!stateAllowed) {
            deleteQuietly(finalKey);
            if (current.kind() == AttachmentKind.TENDER) {
                throw ApiException.conflict("ATTACHMENT_DRAFT_ONLY", "招标文件只能在标段草稿期上传或删除");
            }
            throw ApiException.conflict("BIDDING_CLOSED", "投标已截止或标段不在投标期，不能确认投标附件");
        }
        Attachment locked = attachments.findByIdForUpdate(attachmentId)
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在"));
        if (locked.status() == AttachmentStatus.READY) {
            deleteQuietly(finalKey);
            return locked;
        }
        if (locked.status() != AttachmentStatus.PENDING) {
            deleteQuietly(finalKey);
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "当前附件状态不能确认上传");
        }
        Instant completedNow = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (attachments.markReadyIfPending(attachmentId, finalKey, completedNow) != 1) {
            deleteQuietly(finalKey);
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "附件状态已变化，请刷新后重试");
        }
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("attachmentId", attachmentId);
        details.put("kind", locked.kind().name());
        details.put("fileName", locked.originalName());
        details.put("sizeBytes", locked.sizeBytes());
        details.put("sha256", locked.sha256());
        AuditAction action = locked.kind() == AttachmentKind.TENDER
                ? AuditAction.TENDER_ATTACHMENT_ADDED : AuditAction.BID_ATTACHMENT_UPLOADED;
        audit.append(locked.lotId(), Actor.of(actor), action, details);
        return attachments.findById(attachmentId).orElseThrow();
    }

    /**
     * 删除草稿期的招标文件附件，并把对象存储中的对象尽量删除。
     *
     * @param attachmentId 附件 ID
     * @param actor 当前登录用户
     */
    @Transactional
    public void deleteTenderAttachment(long attachmentId, CurrentUser actor) {
        Attachment current = attachments.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在"));
        if (current.kind() != AttachmentKind.TENDER) {
            throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "当前附件不是招标文件");
        }
        TenderLot lot = lots.findById(current.lotId())
                .orElseThrow(() -> new IllegalStateException("附件所属标段不存在: " + current.lotId()));
        TenderProject project = projects.findById(lot.projectId()).orElseThrow();
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (actor.orgId() != current.ownerOrgId()) {
            throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "无权删除该招标文件");
        }
        TenderLot lockedLot = lots.findByIdForUpdate(current.lotId())
                .orElseThrow(() -> new IllegalStateException("附件所属标段不存在: " + current.lotId()));
        if (lockedLot.status() != LotStatus.DRAFT) {
            throw ApiException.conflict("ATTACHMENT_DRAFT_ONLY", "招标文件只能在标段草稿期上传或删除");
        }
        if (current.status() == AttachmentStatus.DELETED) {
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "附件已经删除");
        }
        if (current.status() != AttachmentStatus.PENDING && current.status() != AttachmentStatus.READY) {
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "当前附件状态不能删除");
        }
        if (attachments.markDeletedIfAllowed(attachmentId) != 1) {
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "附件状态已变化，请刷新后重试");
        }
        try {
            storage.delete(current.objectKey());
        } catch (RuntimeException ignored) {
            // 对象删除失败不影响元数据标记为已删除；未授权方仍无法获取下载凭证。
        }
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("attachmentId", attachmentId);
        details.put("kind", current.kind().name());
        details.put("fileName", current.originalName());
        audit.append(current.lotId(), Actor.of(actor), AuditAction.TENDER_ATTACHMENT_REMOVED, details);
    }

    /**
     * 列出标段中当前用户可看到的附件元数据。
     *
     * @param lotId 标段 ID
     * @param actor 当前登录用户
     * @return 招标文件、投标文件与自己的投标附件元数据
     */
    public AttachmentListing list(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        requireLotVisible(actor, lot, project);
        List<Attachment> bidAttachments = List.of();
        if (canViewBidAttachments(actor, lot, project)) {
            bidAttachments = attachments.findOpenedBid(lotId).stream()
                    .filter(item -> actor.role() != Role.SUPPLIER || item.ownerOrgId() == actor.orgId())
                    .toList();
        }
        Attachment myBidAttachment = null;
        if (actor.role() == Role.SUPPLIER) {
            var bid = bids.findByLotAndSupplier(lotId, actor.orgId()).orElse(null);
            if (bid != null) {
                var revision = bids.findCurrentRevision(bid.id()).orElse(null);
                if (revision != null) {
                    myBidAttachment = attachments.findByBidRevisionId(revision.id()).orElse(null);
                }
            }
        }
        List<Attachment> tenderAttachments = attachments.findReadyTender(lotId);
        boolean draftOwner = actor.role() == Role.PURCHASER
                && project.purchaserOrgId() == actor.orgId()
                && lot.status() == LotStatus.DRAFT;
        if (draftOwner) {
            tenderAttachments = attachments.findByLot(lotId).stream()
                    .filter(item -> item.kind() == AttachmentKind.TENDER
                            && item.status() != AttachmentStatus.DELETED)
                    .toList();
        }
        return new AttachmentListing(tenderAttachments, bidAttachments, myBidAttachment);
    }

    /**
     * 签发短期下载凭证；招标文件返回原文件下载地址。
     *
     * @param attachmentId 附件 ID
     * @param actor 当前登录用户
     * @return 下载凭证描述
     */
    public DownloadIntent download(long attachmentId, CurrentUser actor) {
        Attachment attachment = attachments.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在"));
        TenderLot lot = lots.findById(attachment.lotId())
                .orElseThrow(() -> new IllegalStateException("附件所属标段不存在: " + attachment.lotId()));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        requireLotVisible(actor, lot, project);
        if (attachment.kind() == AttachmentKind.TENDER) {
            if (attachment.status() == AttachmentStatus.DELETED) {
                throw ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在");
            }
            if (attachment.status() != AttachmentStatus.READY) {
                throw ApiException.conflict("ATTACHMENT_NOT_READY", "附件尚未上传完成，不能下载");
            }
            Duration ttl = Duration.ofSeconds(presignTtlSeconds);
            Instant expiresAt = timeSource.now().truncatedTo(ChronoUnit.MILLIS).plus(ttl);
            String url = storage.presignGet(attachment.objectKey(), ttl);
            return new DownloadIntent(attachment, url, expiresAt, false, null, null);
        }
        if (!lot.status().hasOpeningDisclosure()) {
            throw ApiException.conflict("ATTACHMENT_NOT_OPENED", "投标文件开标后才能下载");
        }
        if (attachment.status() != AttachmentStatus.OPENED) {
            throw ApiException.conflict("ATTACHMENT_NOT_OPENED", "投标文件尚未开标通过校验，不能下载");
        }
        if (!canDownloadBid(actor, lot, project, attachment)) {
            throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "当前账号无权下载该投标文件");
        }
        Duration ttl = Duration.ofSeconds(presignTtlSeconds);
        Instant expiresAt = timeSource.now().truncatedTo(ChronoUnit.MILLIS).plus(ttl);
        String url = storage.presignGet(attachment.objectKey(), ttl);
        return new DownloadIntent(attachment, url, expiresAt, true, attachment.fileKey(), attachment.fileIv());
    }

    private boolean canViewBidAttachments(CurrentUser actor, TenderLot lot, TenderProject project) {
        if (!lot.status().hasOpeningDisclosure()) {
            return false;
        }
        return canDownloadBid(actor, lot, project, null);
    }

    private boolean canDownloadBid(CurrentUser actor, TenderLot lot, TenderProject project, Attachment attachment) {
        if (actor.role() == Role.SUPERVISOR) {
            return true;
        }
        if (actor.role() == Role.PURCHASER) {
            return project.purchaserOrgId() == actor.orgId();
        }
        if (actor.role() == Role.EXPERT) {
            return isAssignedExpert(actor, lot.id());
        }
        if (actor.role() == Role.SUPPLIER) {
            return attachment == null || attachment.ownerOrgId() == actor.orgId();
        }
        return false;
    }

    private boolean isAssignedExpert(CurrentUser actor, long lotId) {
        return extensions.findByLot(lotId)
                .map(extension -> Objects.equals(extension.expertReviewerUserId(), actor.id())
                        || extension.expertScorerIds().contains(actor.id()))
                .orElse(false);
    }

    private void requireTenderOwner(CurrentUser actor, Attachment attachment) {
        if (actor.role() != Role.PURCHASER || actor.orgId() != attachment.ownerOrgId()) {
            throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "只有本项目采购人可以确认该招标文件");
        }
    }

    private void requireBidOwner(CurrentUser actor, Attachment attachment) {
        if (actor.role() != Role.SUPPLIER || actor.orgId() != attachment.ownerOrgId()) {
            throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "只有上传该投标附件的供应商可以确认上传");
        }
    }

    private void requireLotVisible(CurrentUser actor, TenderLot lot, TenderProject project) {
        if (actor.role() == Role.SUPPLIER && lot.status() == LotStatus.DRAFT) {
            throw ApiException.notFound("LOT_NOT_FOUND", "标段不存在");
        }
        if (actor.role() == Role.PURCHASER && project.purchaserOrgId() != actor.orgId()) {
            throw ApiException.forbidden("NOT_PROJECT_OWNER", "无权查看其他采购人的项目");
        }
    }

    private ValidFile validateFile(String fileName, String contentType, Long sizeBytes, String sha256) {
        String name = fileName == null ? "" : fileName.trim();
        if (name.isEmpty() || name.length() > 255 || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                || name.chars().anyMatch(ch -> ch < 32 || ch == 127)) {
            throw ApiException.badRequest("ATTACHMENT_FILE_INVALID", "文件名不合法");
        }
        int dot = name.lastIndexOf('.');
        String extension = dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        Set<String> allowedContentTypes = ALLOWED_TYPES.get(extension);
        if (allowedContentTypes == null) {
            throw ApiException.badRequest("ATTACHMENT_TYPE_NOT_ALLOWED", "不支持的附件类型");
        }
        String normalizedType = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        if (!allowedContentTypes.contains(normalizedType)) {
            throw ApiException.badRequest("ATTACHMENT_TYPE_NOT_ALLOWED", "附件类型与扩展名不匹配");
        }
        if (sizeBytes == null || sizeBytes < 1 || sizeBytes > maxFileBytes) {
            throw ApiException.badRequest("ATTACHMENT_SIZE_INVALID", "附件大小必须在 1 字节到 100MB 之间");
        }
        if (sha256 == null || !SHA256_PATTERN.matcher(sha256).matches()) {
            throw ApiException.badRequest("ATTACHMENT_SHA256_INVALID", "附件 SHA-256 格式不合法");
        }
        return new ValidFile(name, normalizedType, sizeBytes, sha256.toLowerCase(Locale.ROOT));
    }

    private void acquireRateLimit(String key, int limitPerMinute, String action) {
        RateLimiter.Decision decision = rateLimiter.tryAcquire(key, limitPerMinute, Duration.ofMinutes(1));
        if (!decision.allowed()) {
            throw new RateLimitExceededException(action, decision.retryAfterSeconds());
        }
    }

    private void deleteQuietly(String objectKey) {
        try {
            storage.delete(objectKey);
        } catch (RuntimeException ignored) {
            // 清理失败只留下孤儿最终对象，业务状态已经回绝。
        }
    }

    /**
     * 校验并归一化后的上传元数据。
     *
     * @param fileName 清理后的原始文件名
     * @param contentType 归一化后的 MIME 类型
     * @param sizeBytes 明文文件字节数
     * @param sha256 小写十六进制 SHA-256
     */
    private record ValidFile(String fileName, String contentType, long sizeBytes, String sha256) {
    }

    /**
     * 上传意图的返回内容。
     *
     * @param attachment 已创建的附件元数据
     * @param uploadUrl 预签名 POST 地址
     * @param uploadFields 浏览器必须原样提交的表单字段
     * @param expiresAt 上传凭证过期时间（UTC）
     */
    public record UploadIntent(Attachment attachment, String uploadUrl,
                               Map<String, String> uploadFields, Instant expiresAt) {
    }

    /**
     * 下载凭证描述。
     *
     * @param attachment 被下载的附件元数据
     * @param url 短时下载地址
     * @param expiresAt 下载凭证过期时间（UTC）
     * @param encrypted 是否为浏览器端加密的密文
     * @param fileKey Base64 文件密钥；未加密时为 null
     * @param iv Base64 GCM 初始化向量；未加密时为 null
     */
    public record DownloadIntent(Attachment attachment, String url, Instant expiresAt,
                                 boolean encrypted, String fileKey, String iv) {
    }

    /**
     * 附件列表结果。
     *
     * @param tenderAttachments 当前用户可见的招标文件元数据
     * @param bidAttachments 当前用户可见的投标文件元数据
     * @param myBidAttachment 当前供应商当前投标版本的附件元数据，可为 null
     */
    public record AttachmentListing(List<Attachment> tenderAttachments, List<Attachment> bidAttachments,
                                    Attachment myBidAttachment) {
    }
}
