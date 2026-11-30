package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.OutboxRepository;
import com.webyildirim.payment.domain.PaymentId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A fake of the outbox for unit tests. The SQL version is tested in PostgresOutboxRepositoryIT. */
public class InMemoryOutboxRepository implements OutboxRepository {

    public static final class Row {
        public final long id;
        public final PaymentId paymentId;
        public final Operation operation;
        public String status = "PENDING";
        public int attempts;
        public Instant nextAttemptAt;
        public Instant lockedUntil;
        public Instant finishedAt;
        public String lastError;

        Row(long id, PaymentId paymentId, Operation operation, Instant now) {
            this.id = id;
            this.paymentId = paymentId;
            this.operation = operation;
            this.nextAttemptAt = now;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private long nextId = 1;

    @Override
    public synchronized void enqueue(PaymentId paymentId, Operation operation, Instant now) {
        rows.add(new Row(nextId++, paymentId, operation, now));
    }

    @Override
    public synchronized List<Task> claimDue(Instant now, int limit, Duration lease) {
        return rows.stream()
                .filter(r -> r.status.equals("PENDING"))
                .filter(r -> !r.nextAttemptAt.isAfter(now))
                .filter(r -> r.lockedUntil == null || !r.lockedUntil.isAfter(now))
                .sorted(Comparator.comparing(r -> r.nextAttemptAt))
                .limit(limit)
                .peek(r -> r.lockedUntil = now.plus(lease))
                .map(r -> new Task(r.id, r.paymentId, r.operation, r.attempts))
                .toList();
    }

    @Override
    public synchronized void markDone(long taskId, Instant now) {
        Row r = row(taskId);
        r.status = "DONE";
        r.finishedAt = now;
        r.lockedUntil = null;
    }

    @Override
    public synchronized void scheduleRetry(long taskId, int attempts, Instant nextAttemptAt, String error) {
        Row r = row(taskId);
        r.attempts = attempts;
        r.nextAttemptAt = nextAttemptAt;
        r.lastError = error;
        r.lockedUntil = null;
    }

    @Override
    public synchronized void markDead(long taskId, int attempts, String error, Instant now) {
        Row r = row(taskId);
        r.status = "DEAD";
        r.attempts = attempts;
        r.lastError = error;
        r.lockedUntil = null;
    }

    /** Last values the cleanup asked with, so that a test can see what the cleanup passed on. */
    public Instant lastCutoff;
    public int deleteCalls;

    @Override
    public synchronized int deleteFinishedBefore(Instant cutoff, int limit) {
        lastCutoff = cutoff;
        deleteCalls++;
        List<Row> victims = rows.stream()
                .filter(r -> r.status.equals("DONE") && r.finishedAt != null && r.finishedAt.isBefore(cutoff))
                .sorted(Comparator.comparing(r -> r.finishedAt))
                .limit(limit).toList();
        rows.removeAll(victims);
        return victims.size();
    }

    @Override
    public synchronized long countPending() {
        return rows.stream().filter(r -> r.status.equals("PENDING")).count();
    }

    public synchronized List<Row> tasks() {
        return List.copyOf(rows);
    }

    public synchronized Row row(long id) {
        return rows.stream().filter(r -> r.id == id).findFirst().orElseThrow();
    }
}
