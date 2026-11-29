package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.OutboxRepository.Task;
import com.webyildirim.payment.application.port.PaymentProvider;
import com.webyildirim.payment.application.port.PaymentProvider.ChargeRequest;
import com.webyildirim.payment.application.port.PaymentProvider.Outcome;
import com.webyildirim.payment.application.port.PaymentProvider.RefundRequest;
import com.webyildirim.payment.application.port.ProviderUnavailableException;
import com.webyildirim.payment.domain.Payment;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.enterprise.context.ApplicationScoped;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Works through the outbox: claim due tasks, call the provider, record the answer.
 *
 * <p>The order matters. The claim is one short transaction, the provider call runs with no transaction
 * open, and the answer is written in a second short transaction. If the process dies after the provider
 * answered but before we wrote it down, the lease runs out, another poller claims the task, calls the
 * provider again with the same payment id and gets the same answer. Nothing is charged twice.
 */
@ApplicationScoped
public class OutboxRelay {

    private static final Logger LOG = System.getLogger(OutboxRelay.class.getName());

    private final OutboxTransactions tx;
    private final PaymentProvider provider;
    private final RelaySettings settings;
    private final Clock clock;
    private final MeterRegistry meters;
    private final AtomicLong backlog = new AtomicLong();

    public OutboxRelay(OutboxTransactions tx, PaymentProvider provider, RelaySettings settings, Clock clock, MeterRegistry meters) {
        this.tx = tx;
        this.provider = provider;
        this.settings = settings;
        this.clock = clock;
        this.meters = meters;
        meters.gauge("payment.outbox.backlog", backlog);
    }

    /** One pass over the due tasks. Returns how many were claimed. */
    public int runOnce() {
        List<Task> tasks = tx.claim(clock.instant(), settings);
        for (Task task : tasks) {
            try {
                process(task);
            } catch (RuntimeException e) {
                // The lease will run out and the task will be tried again. Keep going with the others.
                LOG.log(Level.ERROR, "Outbox task " + task.id() + " failed and will be retried after its lease", e);
            }
        }
        backlog.set(tx.countPending());
        return tasks.size();
    }

    private void process(Task task) {
        Payment payment = tx.load(task);
        Timer.Sample sample = Timer.start(meters);
        Outcome outcome;
        try {
            outcome = call(task, payment);
        } catch (ProviderUnavailableException e) {
            sample.stop(providerTimer(task, "no_answer"));
            noAnswer(task, e.getMessage());
            return;
        }
        sample.stop(providerTimer(task, outcome instanceof Outcome.Approved ? "approved" : "rejected"));
        tx.apply(task, outcome, clock.instant());
    }

    private Outcome call(Task task, Payment payment) {
        return switch (task.operation()) {
            case CHARGE -> provider.charge(new ChargeRequest(payment.id(), payment.amount(), payment.paymentMethodToken()));
            case REFUND -> provider.refund(new RefundRequest(payment.id(), payment.amount(), payment.providerReference()));
        };
    }

    private void noAnswer(Task task, String error) {
        boolean dead = tx.recordNoAnswer(task, error, clock.instant(), settings);
        if (dead) {
            Counter.builder("payment.outbox.dead").tag("operation", task.operation().name()).register(meters).increment();
            LOG.log(Level.WARNING, "Gave up on {0} for payment {1} after {2} attempts. It stays {3} until someone checks with the provider.",
                    task.operation(), task.paymentId(), settings.maxAttempts(), task.operation().waitingStatus());
        }
    }

    private Timer providerTimer(Task task, String outcome) {
        return Timer.builder("payment.provider.calls")
                .tag("operation", task.operation().name())
                .tag("outcome", outcome)
                .register(meters);
    }
}
