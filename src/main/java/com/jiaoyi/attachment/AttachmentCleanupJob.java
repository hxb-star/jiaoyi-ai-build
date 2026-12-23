package com.jiaoyi.attachment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时回收超时未确认的附件上传意图与暂存对象。
 */
@Component
@ConditionalOnProperty(prefix = "app.jobs", name = "enabled", havingValue = "true")
public class AttachmentCleanupJob {

    private final AttachmentCleanupService cleanupService;

    public AttachmentCleanupJob(AttachmentCleanupService cleanupService) {
        this.cleanupService = cleanupService;
    }

    @Scheduled(fixedDelayString = "${app.jobs.attachment-cleanup-interval-ms:60000}",
            initialDelayString = "${app.jobs.attachment-cleanup-initial-delay-ms:5000}")
    public void tick() {
        cleanupService.cleanupStalePending();
    }
}
