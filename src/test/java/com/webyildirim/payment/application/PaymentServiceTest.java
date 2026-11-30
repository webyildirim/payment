package com.webyildirim.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.webyildirim.payment.application.port.PaymentRepository.KeyedPayment;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PaymentServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T10:00:00Z"), ZoneOffset.UTC);
    private final InMemoryPaymentRepository repository = new InMemoryPaymentRepository();
    private final InMemoryOutboxRepository outbox = new InMemoryOutboxRepository();
    private final PaymentService service = new PaymentService(repository, outbox, clock);

    private static final CreatePaymentCommand TEN_EURO = new CreatePaymentCommand(Money.of("10.00", "EUR"), "tok_visa");

    @Test
    void the_same_key_twice_gives_back_the_first_payment_and_creates_nothing() {
        IdempotencyKey key = new IdempotencyKey("order-42-attempt-1");

        CreatePaymentResult first = service.create(key, TEN_EURO);
        CreatePaymentResult second = service.create(key, TEN_EURO);

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.payment().id()).isEqualTo(first.payment().id());
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    void a_new_payment_queues_exactly_one_charge_and_a_replay_queues_nothing() {
        IdempotencyKey key = new IdempotencyKey("k");
        CreatePaymentResult created = service.create(key, TEN_EURO);
        service.create(key, TEN_EURO);

        assertThat(outbox.tasks()).hasSize(1);
        assertThat(outbox.tasks().getFirst().paymentId).isEqualTo(created.payment().id());
        assertThat(outbox.tasks().getFirst().operation).isEqualTo(Operation.CHARGE);
    }

    @Test
    void the_same_key_with_a_different_amount_is_refused() {
        IdempotencyKey key = new IdempotencyKey("order-42-attempt-1");
        service.create(key, TEN_EURO);

        assertThatThrownBy(() -> service.create(key, new CreatePaymentCommand(Money.of("11.00", "EUR"), "tok_visa")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    void the_same_key_with_a_different_card_token_is_refused() {
        IdempotencyKey key = new IdempotencyKey("k");
        service.create(key, TEN_EURO);

        assertThatThrownBy(() -> service.create(key, new CreatePaymentCommand(Money.of("10.00", "EUR"), "tok_other")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void the_same_amount_written_differently_is_the_same_request() {
        IdempotencyKey key = new IdempotencyKey("k");
        CreatePaymentResult first = service.create(key, new CreatePaymentCommand(Money.of("10", "EUR"), "tok_visa"));
        CreatePaymentResult second = service.create(key, new CreatePaymentCommand(Money.of("10.0", "EUR"), "tok_visa"));
        assertThat(second.payment().id()).isEqualTo(first.payment().id());
    }

    @Test
    void different_keys_are_different_payments() {
        CreatePaymentResult a = service.create(new IdempotencyKey("a"), TEN_EURO);
        CreatePaymentResult b = service.create(new IdempotencyKey("b"), TEN_EURO);
        assertThat(a.payment().id()).isNotEqualTo(b.payment().id());
    }

    /**
     * The race the unique index exists for: our lookup finds nothing, then another request with the
     * same key commits first, and our insert is refused. We must return the winner, not a second payment.
     */
    @Test
    void losing_the_race_for_a_key_returns_the_winner() {
        IdempotencyKey key = new IdempotencyKey("race");
        Payment winner = Payment.create(PaymentId.newId(), TEN_EURO.amount(), "tok_visa", clock.instant());
        InMemoryPaymentRepository racing = new InMemoryPaymentRepository() {
            private boolean firstLookup = true;

            @Override
            public synchronized Optional<KeyedPayment> findByIdempotencyKey(IdempotencyKey k) {
                if (firstLookup) {
                    firstLookup = false;
                    super.addIfKeyIsNew(winner, k, TEN_EURO.fingerprint()); // the other request commits now
                    return Optional.empty();
                }
                return super.findByIdempotencyKey(k);
            }
        };

        CreatePaymentResult result = new PaymentService(racing, outbox, clock).create(key, TEN_EURO);

        assertThat(result.payment().id()).isEqualTo(winner.id());
        assertThat(result.replayed()).isTrue();
        assertThat(racing.size()).isEqualTo(1);
        assertThat(outbox.tasks()).as("the loser must not queue a second charge").isEmpty();
    }

    @Test
    void keys_must_be_short_printable_ascii() {
        assertThatThrownBy(() -> new IdempotencyKey("")).isInstanceOf(InvalidIdempotencyKeyException.class);
        assertThatThrownBy(() -> new IdempotencyKey("has space")).isInstanceOf(InvalidIdempotencyKeyException.class);
        assertThatThrownBy(() -> new IdempotencyKey("x".repeat(101))).isInstanceOf(InvalidIdempotencyKeyException.class);
        assertThat(new IdempotencyKey("x".repeat(100)).value()).hasSize(100);
    }

    @Test
    void a_refund_queues_one_refund_and_asking_again_queues_nothing() {
        Payment payment = service.create(new IdempotencyKey("r"), TEN_EURO).payment();
        payment.markSucceeded("ch-1", clock.instant());

        PaymentService.RefundResult first = service.requestRefund(payment.id());
        PaymentService.RefundResult second = service.requestRefund(payment.id());

        assertThat(first.requested()).isTrue();
        assertThat(second.requested()).isFalse();
        assertThat(first.payment().status()).isEqualTo(com.webyildirim.payment.domain.PaymentStatus.REFUND_PENDING);
        assertThat(outbox.tasks()).extracting(r -> r.operation).containsExactly(Operation.CHARGE, Operation.REFUND);
    }

    @Test
    void a_payment_that_never_succeeded_cannot_be_refunded() {
        Payment payment = service.create(new IdempotencyKey("p"), TEN_EURO).payment();

        assertThatThrownBy(() -> service.requestRefund(payment.id()))
                .isInstanceOf(com.webyildirim.payment.domain.IllegalTransitionException.class);
        assertThat(outbox.tasks()).extracting(r -> r.operation).containsExactly(Operation.CHARGE);
    }

    @Test
    void refunding_an_unknown_payment_is_not_found() {
        assertThatThrownBy(() -> service.requestRefund(PaymentId.newId())).isInstanceOf(PaymentNotFoundException.class);
    }
}
