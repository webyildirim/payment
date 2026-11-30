package com.webyildirim.payment.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.webyildirim.payment.application.IdempotencyKey;
import com.webyildirim.payment.application.Operation;
import com.webyildirim.payment.application.port.OutboxRepository;
import com.webyildirim.payment.application.port.OutboxRepository.Task;
import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PostgresOutboxRepositoryIT {

    /** Far in the future, so tasks made by other test classes (due "now") never get in the way. */
    private static final Instant FUTURE = Instant.parse("2100-01-01T00:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(30);

    @Inject
    OutboxRepository outbox;

    @Inject
    PaymentRepository payments;

    private PaymentId queuedPayment(Instant due) {
        Payment p = Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", null, Instant.parse("2026-01-01T00:00:00Z"));
        QuarkusTransaction.requiringNew().run(() -> {
            payments.addIfKeyIsNew(p, new IdempotencyKey(UUID.randomUUID().toString()), "fp");
            outbox.enqueue(p.id(), Operation.CHARGE, due);
        });
        return p.id();
    }

    private List<Task> claimAt(Instant now, int limit) {
        return QuarkusTransaction.requiringNew().call(() -> outbox.claimDue(now, limit, LEASE));
    }

    @Test
    void a_claimed_task_is_not_handed_out_again_until_its_lease_runs_out() {
        Instant due = FUTURE.plusSeconds(10_000);
        PaymentId id = queuedPayment(due);

        assertThat(claimAt(due, 1000)).extracting(Task::paymentId).contains(id);
        assertThat(claimAt(due.plusSeconds(29), 1000)).extracting(Task::paymentId).doesNotContain(id);
        assertThat(claimAt(due.plus(LEASE), 1000)).extracting(Task::paymentId).contains(id);
    }

    @Test
    void a_task_that_is_not_due_yet_stays_put() {
        Instant due = FUTURE.plusSeconds(20_000);
        PaymentId id = queuedPayment(due);
        assertThat(claimAt(due.minusSeconds(1), 1000)).extracting(Task::paymentId).doesNotContain(id);
    }

    /**
     * Two pollers claim at the same moment. The first holds its transaction open; the second must skip the
     * locked rows and take others instead of waiting or taking the same ones.
     */
    @Test
    void two_pollers_at_once_never_get_the_same_task() throws Exception {
        Instant due = FUTURE.plusSeconds(30_000);
        for (int i = 0; i < 6; i++) {
            queuedPayment(due);
        }
        Instant now = due.plusSeconds(1);
        CountDownLatch firstClaimed = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> QuarkusTransaction.requiringNew().call(() -> {
                List<Task> tasks = outbox.claimDue(now, 3, LEASE);
                firstClaimed.countDown();
                releaseFirst.await();
                return tasks;
            }));
            firstClaimed.await();
            var second = pool.submit(() -> claimAt(now, 3));
            List<Task> secondTasks;
            try {
                secondTasks = second.get(5, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new AssertionError("the second poller waited for the first one's locks instead of skipping them");
            } finally {
                releaseFirst.countDown();
            }

            assertThat(first.get()).hasSize(3);
            assertThat(secondTasks).hasSize(3);
            assertThat(secondTasks).extracting(Task::id).doesNotContainAnyElementsOf(first.get().stream().map(Task::id).toList());
        }
    }

    @Test
    void a_done_task_is_never_claimed_again() {
        Instant due = FUTURE.plusSeconds(40_000);
        PaymentId id = queuedPayment(due);
        Task task = claimAt(due, 1000).stream().filter(t -> t.paymentId().equals(id)).findFirst().orElseThrow();
        QuarkusTransaction.requiringNew().run(() -> outbox.markDone(task.id(), due));

        assertThat(claimAt(due.plus(Duration.ofHours(1)), 1000)).extracting(Task::paymentId).doesNotContain(id);
    }
}
