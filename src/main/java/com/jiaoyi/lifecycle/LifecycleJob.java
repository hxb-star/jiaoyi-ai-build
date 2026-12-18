package com.jiaoyi.lifecycle;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.jobs", name = "enabled", havingValue = "true")
public class LifecycleJob {

    private final LifecycleWorker worker;

    public LifecycleJob(LifecycleWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${app.jobs.poll-interval-ms:1000}",
            initialDelayString = "${app.jobs.initial-delay-ms:1000}")
    public void tick() {
        worker.runDueWork();
    }
}
