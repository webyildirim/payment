package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.OutboxRepository;
import com.webyildirim.payment.application.port.OutboxRepository.Task;
import com.webyildirim.payment.application.port.PaymentProvider.Outcome;
import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Payment;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Instant;
import java.util.List;

/**
 * The short transactions around a provider call. They live in their own bean so that the relay can
 * call the provider between them, with no transaction and no database connection held open.
 */
@ApplicationScoped
public class OutboxTransactions {

    private static final Logger LOG = System.getLogger(OutboxTransactions.class.getName());

    private final OutboxRepository outbox;
    private final PaymentRepository payments;

    public OutboxTransactions(OutboxRepository outbox, PaymentRepository payments) {
        this.outbox = outbox;
        this.payments = payments;
    }

    @Transactional
    public List<Task> claim(Instant now, RelaySettings settings) {
        return outbox.claimDue(now, settings.batchSize(), settings.lease());
    }

    @Transactional
    public Payment load(Task task) {
        return payments.findById(task.paymentId())
                .orElseThrow(() -> new IllegalStateException("Outbox task " + task.id() + " points at a missing payment"));
    }

    /** Applies the provider's answer to the payment and closes the task, in one transaction. */
    @Transactional
    public void apply(Task task, Outcome outcome, Instant now) {
        Payment payment = load(task);
        if (payment.status() != task.operation().waitingStatus()) {
            // Another poller got here first, after our lease ran out. The provider gave it the same answer.
            LOG.log(Level.INFO, "Payment {0} is already {1}, closing outbox task {2}", payment.id(), payment.status(), task.id());
            outbox.markDone(task.id(), now);
            return;
        }
        switch (task.operation()) {
            case CHARGE -> {
                switch (outcome) {
                    case Outcome.Approved a -> payment.markSucceeded(a.providerReference(), now);
                    case Outcome.Rejected r -> payment.markDeclined(r.reason(), now);
                }
            }
            case REFUND -> {
                switch (outcome) {
                    case Outcome.Approved a -> payment.markRefunded(now);
                    case Outcome.Rejected r -> payment.markRefundRejected(r.reason(), now);
                }
            }
        }
        payments.update(payment);
        outbox.markDone(task.id(), now);
    }

    /** @return true if the task was given up on */
    @Transactional
    public boolean recordNoAnswer(Task task, String error, Instant now, RelaySettings settings) {
        int attempts = task.attempts() + 1;
        String trimmed = error == null ? null : error.substring(0, Math.min(error.length(), 200));
        if (attempts >= settings.maxAttempts()) {
            outbox.markDead(task.id(), attempts, trimmed, now);
            return true;
        }
        outbox.scheduleRetry(task.id(), attempts, now.plus(settings.retryDelay(attempts)), trimmed);
        return false;
    }

    /** One batch of the cleanup, in its own short transaction so that a big backlog never becomes one big delete. */
    @Transactional
    public int deleteFinished(Instant cutoff, int limit) {
        return outbox.deleteFinishedBefore(cutoff, limit);
    }

    @Transactional
    public long countPending() {
        return outbox.countPending();
    }
}
