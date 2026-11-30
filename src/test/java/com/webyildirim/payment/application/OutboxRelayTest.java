package com.webyildirim.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.webyildirim.payment.application.port.PaymentProvider;
import com.webyildirim.payment.application.port.ProviderUnavailableException;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class OutboxRelayTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
    private final InMemoryPaymentRepository payments = new InMemoryPaymentRepository();
    private final InMemoryOutboxRepository outbox = new InMemoryOutboxRepository();
    private final ScriptedProvider provider = new ScriptedProvider();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final RelaySettings settings = new RelaySettings(10, Duration.ofSeconds(30), Duration.ofSeconds(2), Duration.ofSeconds(60), 4);
    private final PaymentService service = new PaymentService(payments, outbox, TestRates.none(clock), clock);
    private final OutboxRelay relay = new OutboxRelay(new OutboxTransactions(outbox, payments), provider, settings, clock, meters);

    private Payment newPayment() {
        return service.create(new IdempotencyKey("k-" + System.nanoTime()),
                new CreatePaymentCommand(Money.of("20.00", "EUR"), "tok_visa", null)).payment();
    }

    private PaymentStatus statusOf(Payment p) {
        return payments.findById(p.id()).orElseThrow().status();
    }

    @Test
    void an_approved_charge_makes_the_payment_succeed_and_closes_the_task() {
        Payment payment = newPayment();
        provider.next(() -> new PaymentProvider.Outcome.Approved("ref-1"));

        assertThat(relay.runOnce()).isEqualTo(1);

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payments.findById(payment.id()).orElseThrow().providerReference()).isEqualTo("ref-1");
        assertThat(outbox.tasks().getFirst().status).isEqualTo("DONE");
        assertThat(relay.runOnce()).as("nothing left to do").isZero();
    }

    @Test
    void a_rejected_charge_declines_the_payment() {
        Payment payment = newPayment();
        provider.next(() -> new PaymentProvider.Outcome.Rejected("card_declined"));

        relay.runOnce();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.DECLINED);
        assertThat(payments.findById(payment.id()).orElseThrow().failureReason()).isEqualTo("card_declined");
    }

    @Test
    void no_answer_keeps_the_payment_pending_and_retries_later_with_the_same_payment_id() {
        Payment payment = newPayment();
        provider.next(() -> { throw new ProviderUnavailableException("timeout"); });
        provider.next(() -> new PaymentProvider.Outcome.Approved("ref-2"));

        relay.runOnce();
        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.PENDING);
        assertThat(outbox.tasks().getFirst().attempts).isEqualTo(1);
        assertThat(outbox.tasks().getFirst().lastError).isEqualTo("timeout");

        assertThat(relay.runOnce()).as("not due yet").isZero();

        clock.advance(Duration.ofSeconds(2));
        relay.runOnce();
        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(provider.chargedIds).containsExactly(payment.id().toString(), payment.id().toString());
    }

    @Test
    void the_wait_between_attempts_doubles_and_is_capped() {
        assertThat(settings.retryDelay(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(settings.retryDelay(2)).isEqualTo(Duration.ofSeconds(4));
        assertThat(settings.retryDelay(3)).isEqualTo(Duration.ofSeconds(8));
        assertThat(settings.retryDelay(10)).isEqualTo(Duration.ofSeconds(60));
        assertThat(settings.retryDelay(1000)).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void after_the_last_attempt_the_task_is_dead_and_the_payment_is_still_pending() {
        Payment payment = newPayment();
        for (int i = 0; i < settings.maxAttempts(); i++) {
            provider.next(() -> { throw new ProviderUnavailableException("down"); });
        }

        for (int i = 0; i < settings.maxAttempts(); i++) {
            relay.runOnce();
            clock.advance(Duration.ofMinutes(5));
        }

        assertThat(outbox.tasks().getFirst().status).isEqualTo("DEAD");
        assertThat(outbox.tasks().getFirst().attempts).isEqualTo(settings.maxAttempts());
        // Not DECLINED: we never heard a no. Someone has to ask the provider what happened.
        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.PENDING);
        assertThat(meters.get("payment.outbox.dead").counter().count()).isEqualTo(1.0);
        assertThat(relay.runOnce()).isZero();
    }

    @Test
    void a_task_whose_payment_was_already_settled_is_closed_without_touching_the_payment() {
        Payment payment = newPayment();
        provider.next(() -> new PaymentProvider.Outcome.Approved("ref-1"));
        relay.runOnce();

        // Simulate a second poller whose lease ran out: the same task shows up again.
        outbox.tasks().getFirst().status = "PENDING";
        provider.next(() -> new PaymentProvider.Outcome.Approved("ref-1"));
        relay.runOnce();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(outbox.tasks().getFirst().status).isEqualTo("DONE");
    }

    @Test
    void a_task_that_blows_up_does_not_stop_the_others() {
        Payment first = newPayment();
        Payment second = newPayment();
        provider.next(() -> { throw new IllegalStateException("bug in an adapter"); });
        provider.next(() -> new PaymentProvider.Outcome.Approved("ref-2"));

        relay.runOnce();

        assertThat(statusOf(first)).isEqualTo(PaymentStatus.PENDING);
        assertThat(statusOf(second)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(outbox.tasks().getFirst().lockedUntil).as("leased, so it comes back after 30 s").isNotNull();
    }

    private Payment succeededPayment() {
        Payment payment = newPayment();
        provider.next(() -> new PaymentProvider.Outcome.Approved("ch-1"));
        relay.runOnce();
        return payment;
    }

    @Test
    void an_approved_refund_makes_the_payment_refunded() {
        Payment payment = succeededPayment();
        service.requestRefund(payment.id());
        provider.next(() -> new PaymentProvider.Outcome.Approved("re-1"));

        relay.runOnce();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(provider.refundedReferences).containsExactly("ch-1");
    }

    @Test
    void a_rejected_refund_puts_the_payment_back_to_succeeded() {
        Payment payment = succeededPayment();
        service.requestRefund(payment.id());
        provider.next(() -> new PaymentProvider.Outcome.Rejected("too_late"));

        relay.runOnce();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payments.findById(payment.id()).orElseThrow().failureReason()).isEqualTo("too_late");
    }

    @Test
    void provider_calls_are_counted_by_outcome() {
        newPayment();
        newPayment();
        provider.next(() -> new PaymentProvider.Outcome.Approved("a"));
        provider.next(() -> new PaymentProvider.Outcome.Rejected("no"));

        relay.runOnce();

        assertThat(meters.get("payment.provider.calls").tag("outcome", "approved").timer().count()).isEqualTo(1);
        assertThat(meters.get("payment.provider.calls").tag("outcome", "rejected").timer().count()).isEqualTo(1);
    }

    /** Answers with whatever the test queued, in order, and remembers which payments it was asked about. */
    private static class ScriptedProvider implements PaymentProvider {
        private final Deque<Supplier<Outcome>> script = new ArrayDeque<>();
        final List<String> chargedIds = new ArrayList<>();
        final List<String> refundedReferences = new ArrayList<>();

        void next(Supplier<Outcome> answer) {
            script.add(answer);
        }

        @Override
        public Outcome charge(ChargeRequest request) {
            chargedIds.add(request.paymentId().toString());
            return script.removeFirst().get();
        }

        @Override
        public Outcome refund(RefundRequest request) {
            refundedReferences.add(request.providerReference());
            return script.removeFirst().get();
        }
    }
}
