package com.webyildirim.payment.application;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Clock;
import java.time.Instant;

/**
 * Removes finished outbox tasks once they are older than the retention. The payment row already holds the
 * outcome and the idempotency key, so a finished task is only a receipt (ADR-0009). Tasks given up on are
 * kept on purpose: someone has to look at them.
 */
@ApplicationScoped
public class OutboxCleanup {

    private final OutboxTransactions tx;
    private final CleanupSettings settings;
    private final Clock clock;
    private final MeterRegistry meters;

    public OutboxCleanup(OutboxTransactions tx, CleanupSettings settings, Clock clock, MeterRegistry meters) {
        this.tx = tx;
        this.settings = settings;
        this.clock = clock;
        this.meters = meters;
    }

    /**
     * Deletes in batches until a batch comes back short, each batch in its own transaction.
     *
     * @return how many rows were deleted
     */
    public int runOnce() {
        Instant cutoff = clock.instant().minus(settings.outboxRetention());
        int total = 0;
        int deleted;
        do {
            deleted = tx.deleteFinished(cutoff, settings.batchSize());
            total += deleted;
        } while (deleted == settings.batchSize());
        if (total > 0) {
            meters.counter("payment.outbox.cleaned").increment(total);
        }
        return total;
    }
}
