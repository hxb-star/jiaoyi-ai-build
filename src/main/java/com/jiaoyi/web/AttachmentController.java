package com.jiaoyi.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.attachment.Attachment;
import com.jiaoyi.attachment.AttachmentService;
import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.web.ApiDtos.AttachmentDownloadResponse;
import com.jiaoyi.web.ApiDtos.AttachmentUploadRequest;
import com.jiaoyi.web.ApiDtos.AttachmentUploadResponse;
import com.jiaoyi.web.ApiDtos.AttachmentView;
import com.jiaoyi.web.ApiDtos.LotAttachmentsResponse;

/**
 * 附件元数据与短时存储凭证接口；真正的文件字节由浏览器直接与 MinIO 交换。
 */
@RestController
@RequestMapping("/api")
public class AttachmentController {

    private final CurrentUserService currentUser;
    private final AttachmentService attachments;
    private final OrganizationRepository organizations;

    public AttachmentController(CurrentUserService currentUser, AttachmentService attachments,
                                OrganizationRepository organizations) {
        this.currentUser = currentUser;
        this.attachments = attachments;
        this.organizations = organizations;
    }

    /**
     * 创建附件上传意图并返回预签名 POST 凭证。
     *
     * @param lotId 标段 ID
     * @param request 附件元数据
     * @return 上传意图
     */
    @PostMapping("/lots/{lotId}/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public AttachmentUploadResponse createUpload(@PathVariable long lotId,
                                                 @RequestBody AttachmentUploadRequest request) {
        AttachmentService.UploadIntent intent = attachments.createUpload(lotId, currentUser.require(),
                request.kind(), request.fileName(), request.contentType(), request.sizeBytes(), request.sha256());
        return new AttachmentUploadResponse(intent.attachment().id(), intent.attachment().status().name(),
                intent.uploadUrl(), intent.uploadFields(), intent.expiresAt());
    }

    /**
     * 确认浏览器已经完成对象直传。
     *
     * @param attachmentId 附件 ID
     * @return 完成后的附件元数据
     */
    @PostMapping("/attachments/{attachmentId}/complete")
    public AttachmentView completeUpload(@PathVariable long attachmentId) {
        return toView(attachments.completeUpload(attachmentId, currentUser.require()));
    }

    /**
     * 删除草稿期的招标文件附件。
     *
     * @param attachmentId 附件 ID
     */
    @DeleteMapping("/attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTenderAttachment(@PathVariable long attachmentId) {
        attachments.deleteTenderAttachment(attachmentId, currentUser.require());
    }

    /**
     * 列出当前用户可见的附件元数据。
     *
     * @param lotId 标段 ID
     * @return 招标文件与投标文件列表
     */
    @GetMapping("/lots/{lotId}/attachments")
    public LotAttachmentsResponse list(@PathVariable long lotId) {
        AttachmentService.AttachmentListing listing = attachments.list(lotId, currentUser.require());
        return new LotAttachmentsResponse(toViews(listing.tenderAttachments()),
                toViews(listing.bidAttachments()),
                listing.myBidAttachment() == null ? null : toView(listing.myBidAttachment()));
    }

    /**
     * 取得短时下载凭证与所需的解密参数。
     *
     * @param attachmentId 附件 ID
     * @return 下载凭证描述
     */
    @GetMapping("/attachments/{attachmentId}/download")
    public AttachmentDownloadResponse download(@PathVariable long attachmentId) {
        AttachmentService.DownloadIntent intent = attachments.download(attachmentId, currentUser.require());
        return new AttachmentDownloadResponse(intent.url(), intent.expiresAt(),
                intent.attachment().originalName(), intent.attachment().contentType(),
                intent.attachment().sizeBytes(), intent.attachment().sha256(),
                intent.encrypted(), intent.fileKey(), intent.iv());
    }

    private List<AttachmentView> toViews(List<Attachment> rows) {
        return rows.stream().map(this::toView).toList();
    }

    private AttachmentView toView(Attachment attachment) {
        return new AttachmentView(
                attachment.id(),
                attachment.lotId(),
                attachment.kind().name(),
                attachment.originalName(),
                attachment.contentType(),
                attachment.sizeBytes(),
                attachment.sha256(),
                attachment.status().name(),
                attachment.bidRevisionId(),
                organizations.nameOf(attachment.ownerOrgId()),
                attachment.createdAt(),
                attachment.completedAt(),
                attachment.openedAt());
    }
}
