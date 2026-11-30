package com.webyildirim.payment.adapter.in.scheduler;

import com.webyildirim.payment.application.OutboxRelay;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;

/** Runs the relay on a timer. Safe with several replicas: the claim query never hands one task to two pollers. */
@ApplicationScoped
class OutboxPoller {

    private final OutboxRelay relay;

    OutboxPoller(OutboxRelay relay) {
        this.relay = relay;
    }

    @Scheduled(every = "${payment.relay.interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void poll() {
        relay.runOnce();
    }
}
