package com.webyildirim.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.webyildirim.payment.application.port.OutboxRepository.Task;
import com.webyildirim.payment.domain.PaymentId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OutboxCleanupTest {

    private static final Instant NOW = Instant.parse("2026-02-01T00:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);
    private final InMemoryOutboxRepository outbox = new InMemoryOutboxRepository();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OutboxCleanup cleanup = new OutboxCleanup(
            new OutboxTransactions(outbox, new InMemoryPaymentRepository()),
            new CleanupSettings(Duration.ofDays(30), 10), clock, meters);

    private void finishedTasks(int count) {
        for (int i = 0; i < count; i++) {
            outbox.enqueue(PaymentId.newId(), Operation.CHARGE, NOW.minus(Duration.ofDays(60)));
            outbox.markDone(outbox.tasks().getLast().id, NOW.minus(Duration.ofDays(40)));
        }
    }

    @Test
    void it_asks_for_rows_older_than_now_minus_the_retention() {
        cleanup.runOnce();

        assertThat(outbox.lastCutoff).isEqualTo(Instant.parse("2026-01-02T00:00:00Z"));
    }

    @Test
    void it_keeps_deleting_batch_after_batch_until_one_comes_back_short() {
        finishedTasks(25);

        int deleted = cleanup.runOnce();

        assertThat(deleted).isEqualTo(25);
        assertThat(outbox.deleteCalls).isEqualTo(3); // 10, 10, 5
        assertThat(outbox.tasks()).isEmpty();
    }

    @Test
    void a_backlog_that_is_an_exact_multiple_of_the_batch_costs_one_extra_empty_call() {
        finishedTasks(20);

        assertThat(cleanup.runOnce()).isEqualTo(20);
        assertThat(outbox.deleteCalls).isEqualTo(3); // 10, 10, 0
    }

    @Test
    void it_counts_what_it_deleted_and_stays_quiet_when_there_was_nothing_to_do() {
        cleanup.runOnce();
        assertThat(meters.find("payment.outbox.cleaned").counter()).isNull();

        finishedTasks(3);
        cleanup.runOnce();
        assertThat(meters.get("payment.outbox.cleaned").counter().count()).isEqualTo(3.0);
    }
}
