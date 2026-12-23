package com.jiaoyi.attachment;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.jiaoyi.common.TimeSource;

/**
 * 附件暂存对象回收服务：把超时仍未确认的 PENDING 上传意图标记为 DELETED，
 * 并尽力删除对象存储中的暂存对象；配合 MinIO 生命周期规则兜底清理孤儿对象。
 */
@Service
public class AttachmentCleanupService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentCleanupService.class);
    private static final int BATCH_SIZE = 100;

    private final AttachmentRepository attachments;
    private final AttachmentStorage storage;
    private final TimeSource timeSource;
    private final long pendingExpireSeconds;

    public AttachmentCleanupService(
            AttachmentRepository attachments,
            AttachmentStorage storage,
            TimeSource timeSource,
            @Value("${app.attachments.pending-expire-seconds:900}") long pendingExpireSeconds) {
        this.attachments = attachments;
        this.storage = storage;
        this.timeSource = timeSource;
        this.pendingExpireSeconds = pendingExpireSeconds;
    }

    /**
     * 回收一批超过有效期仍未确认的上传意图。
     *
     * @return 本轮标记为 DELETED 的附件数量
     */
    public int cleanupStalePending() {
        Instant cutoff = timeSource.now().minusSeconds(pendingExpireSeconds);
        int cleaned = 0;
        for (Attachment stale : attachments.findStalePending(cutoff, BATCH_SIZE)) {
            // 先条件更新元数据，避免与 completeUpload 并发时误删已经 READY 的最终对象。
            if (attachments.markDeletedIfPending(stale.id()) != 1) {
                continue;
            }
            try {
                storage.delete(stale.objectKey());
            } catch (RuntimeException e) {
                // 暂存对象删除失败只留下孤儿对象，等待 MinIO 生命周期规则兜底清理。
                log.warn("过期暂存对象删除失败，等待对象存储生命周期规则清理: attachmentId={}, objectKey={}",
                        stale.id(), stale.objectKey());
            }
            cleaned++;
        }
        return cleaned;
    }
}
