package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.PaymentStatus;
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
    private final PaymentService service = new PaymentService(repository, outbox, TestRates.none(clock), clock);

    private static final CreatePaymentCommand TEN_EURO = new CreatePaymentCommand(Money.of("10.00", "EUR"), "tok_visa", null);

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

        assertThatThrownBy(() -> service.create(key, new CreatePaymentCommand(Money.of("11.00", "EUR"), "tok_visa", null)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    void the_same_key_with_a_different_card_token_is_refused() {
        IdempotencyKey key = new IdempotencyKey("k");
        service.create(key, TEN_EURO);

        assertThatThrownBy(() -> service.create(key, new CreatePaymentCommand(Money.of("10.00", "EUR"), "tok_other", null)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void the_same_amount_written_differently_is_the_same_request() {
        IdempotencyKey key = new IdempotencyKey("k");
        CreatePaymentResult first = service.create(key, new CreatePaymentCommand(Money.of("10", "EUR"), "tok_visa", null));
        CreatePaymentResult second = service.create(key, new CreatePaymentCommand(Money.of("10.0", "EUR"), "tok_visa", null));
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
        Payment winner = Payment.create(PaymentId.newId(), TEN_EURO.amount(), "tok_visa", null, clock.instant());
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

        CreatePaymentResult result = new PaymentService(racing, outbox, TestRates.none(clock), clock).create(key, TEN_EURO);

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

    private static CreatePaymentCommand withReference(String reference) {
        return new CreatePaymentCommand(Money.of("10.00", "EUR"), "tok_visa", reference);
    }

    @Test
    void a_request_without_a_reference_keeps_the_fingerprint_it_always_had() {
        // SHA-256 of "10.00|EUR|tok_visa". If this changes, every key stored before the change is refused on retry.
        assertThat(TEN_EURO.fingerprint()).isEqualTo("bab332a39b021ea8693690a5847f5e9a64f94346cd3d5690781207b44c215fa7");
    }

    @Test
    void the_same_key_with_a_different_external_reference_is_refused() {
        IdempotencyKey key = new IdempotencyKey("order-42-attempt-1");
        service.create(key, withReference("ORD-1"));

        assertThatThrownBy(() -> service.create(key, withReference("ORD-2")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThatThrownBy(() -> service.create(key, TEN_EURO))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    void the_same_key_and_the_same_reference_replays_the_first_payment() {
        IdempotencyKey key = new IdempotencyKey("order-42-attempt-1");
        CreatePaymentResult first = service.create(key, withReference("ORD-1"));
        CreatePaymentResult second = service.create(key, withReference("ORD-1"));

        assertThat(second.replayed()).isTrue();
        assertThat(second.payment().id()).isEqualTo(first.payment().id());
        assertThat(second.payment().externalReference()).isEqualTo("ORD-1");
    }

    @Test
    void several_attempts_for_one_order_are_all_found_by_its_reference() {
        service.create(new IdempotencyKey("a1"), withReference("ORD-1"));
        service.create(new IdempotencyKey("a2"), withReference("ORD-1"));
        service.create(new IdempotencyKey("b1"), withReference("ORD-2"));
        service.create(new IdempotencyKey("c1"), TEN_EURO);

        assertThat(service.search(PaymentFilter.byReference("ORD-1"), 0, 10).items()).hasSize(2)
                .allSatisfy(p -> assertThat(p.externalReference()).isEqualTo("ORD-1"));
        assertThat(service.search(PaymentFilter.byReference("ORD-3"), 0, 10).items()).isEmpty();
        assertThat(service.search(PaymentFilter.byReference("ORD-3"), 0, 10).hasNext()).isFalse();
    }

    @Test
    void paging_walks_every_match_once_and_hasNext_is_true_until_the_last_page() {
        for (int i = 0; i < 5; i++) {
            service.create(new IdempotencyKey("k" + i), withReference("ORD-1"));
        }

        PaymentPage first = service.search(PaymentFilter.byReference("ORD-1"), 0, 2);
        PaymentPage second = service.search(PaymentFilter.byReference("ORD-1"), 1, 2);
        PaymentPage third = service.search(PaymentFilter.byReference("ORD-1"), 2, 2);

        assertThat(first.items()).hasSize(2);
        assertThat(first.hasNext()).isTrue();
        assertThat(second.items()).hasSize(2);
        assertThat(second.hasNext()).isTrue();
        assertThat(third.items()).hasSize(1);
        assertThat(third.hasNext()).isFalse();
        assertThat(java.util.stream.Stream.of(first, second, third).flatMap(p -> p.items().stream()).map(Payment::id))
                .doesNotHaveDuplicates().hasSize(5);
    }

    @Test
    void a_page_that_ends_exactly_at_the_last_match_has_no_next_page() {
        service.create(new IdempotencyKey("k1"), withReference("ORD-1"));
        service.create(new IdempotencyKey("k2"), withReference("ORD-1"));

        PaymentPage page = service.search(PaymentFilter.byReference("ORD-1"), 0, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void a_payment_is_stored_with_its_value_in_the_default_currency_and_a_replay_keeps_it() {
        PaymentService withRates = new PaymentService(repository, outbox, TestRates.loaded(clock), clock);
        IdempotencyKey key = new IdempotencyKey("usd-1");
        CreatePaymentCommand usd = new CreatePaymentCommand(Money.of("110.00", "USD"), "tok_visa", null);

        Payment created = withRates.create(key, usd).payment();
        Payment replayed = withRates.create(key, usd).payment();

        assertThat(created.conversion().amountInDefault()).isEqualTo(Money.of("100.00", "EUR"));
        assertThat(created.conversion().rate()).isEqualByComparingTo("0.909090909091");
        assertThat(created.conversion().rateDate()).isEqualTo(TestRates.TABLE.date());
        assertThat(replayed.conversion()).isEqualTo(created.conversion());
    }

    @Test
    void without_a_usable_rate_the_payment_is_still_created_just_without_a_conversion() {
        // TestRates.none: the rates were never fetched.
        Payment payment = service.create(new IdempotencyKey("no-rates"), TEN_EURO).payment();

        assertThat(payment.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.conversion()).isNull();
        assertThat(outbox.tasks()).hasSize(1);
    }
}
