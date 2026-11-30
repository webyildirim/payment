package com.webyildirim.payment.adapter.in.scheduler;

import com.webyildirim.payment.application.OutboxCleanup;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;

/** Runs the cleanup on a timer. Safe with several replicas: the delete skips rows another replica has locked. */
@ApplicationScoped
class OutboxCleanupJob {

    private final OutboxCleanup cleanup;

    OutboxCleanupJob(OutboxCleanup cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(every = "${payment.cleanup.interval}", delayed = "1m", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void clean() {
        cleanup.runOnce();
    }
}
