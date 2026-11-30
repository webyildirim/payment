package com.webyildirim.payment.application.port;

import com.webyildirim.payment.application.Operation;
import com.webyildirim.payment.domain.PaymentId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** The queue of provider calls still to be made. All methods need a transaction. */
public interface OutboxRepository {

    void enqueue(PaymentId paymentId, Operation operation, Instant now);

    /**
     * Takes up to {@code limit} due tasks and leases them until {@code now + lease}. Two pollers running at
     * the same time must never get the same task. A task whose lease ran out (its poller died) is due again.
     */
    List<Task> claimDue(Instant now, int limit, Duration lease);

    void markDone(long taskId, Instant now);

    void scheduleRetry(long taskId, int attempts, Instant nextAttemptAt, String error);

    /** Gives up on a task. The payment keeps its waiting status and needs a human. */
    void markDead(long taskId, int attempts, String error, Instant now);

    long countPending();

    /**
     * Deletes up to {@code limit} finished tasks (status DONE) that finished before {@code cutoff}, oldest
     * first, and returns how many it deleted. Pending tasks and tasks that were given up on are never
     * touched: the first still have work to do, the second need a human. Two cleaners running at the same
     * time must not wait for each other.
     */
    int deleteFinishedBefore(Instant cutoff, int limit);

    record Task(long id, PaymentId paymentId, Operation operation, int attempts) {}
}
