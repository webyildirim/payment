package com.webyildirim.payment.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.webyildirim.payment.application.IdempotencyKey;
import com.webyildirim.payment.application.PaymentFilter;
import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import com.webyildirim.payment.domain.PaymentStatus;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Runs against a real Postgres started by Dev Services, with the schema built by Liquibase. */
@QuarkusTest
class PostgresPaymentRepositoryIT {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");

    @Inject
    PaymentRepository repository;

    @Inject
    EntityManager em;

    @Test
    void a_saved_payment_comes_back_the_same() {
        Payment payment = Payment.create(PaymentId.newId(), Money.of("1234.56", "EUR"), "tok_visa", null, T0);
        QuarkusTransaction.requiringNew().run(() -> repository.addIfKeyIsNew(payment, new IdempotencyKey(java.util.UUID.randomUUID().toString()), "fp"));

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(payment.id())).orElseThrow();

        assertThat(loaded.amount()).isEqualTo(Money.of("1234.56", "EUR"));
        assertThat(loaded.amount().amount()).hasToString("1234.56");
        assertThat(loaded.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(loaded.paymentMethodToken()).isEqualTo("tok_visa");
        assertThat(loaded.createdAt()).isEqualTo(T0);
    }

    @Test
    void a_status_change_is_stored() {
        Payment payment = Payment.create(PaymentId.newId(), Money.of("5", "JPY"), "tok", null, T0);
        QuarkusTransaction.requiringNew().run(() -> repository.addIfKeyIsNew(payment, new IdempotencyKey(java.util.UUID.randomUUID().toString()), "fp"));

        QuarkusTransaction.requiringNew().run(() -> {
            Payment p = repository.findById(payment.id()).orElseThrow();
            p.markDeclined("insufficient_funds", T0.plusSeconds(1));
            repository.update(p);
        });

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(payment.id())).orElseThrow();
        assertThat(loaded.status()).isEqualTo(PaymentStatus.DECLINED);
        assertThat(loaded.failureReason()).isEqualTo("insufficient_funds");
    }

    @Test
    void a_second_payment_with_a_taken_key_is_not_stored() {
        IdempotencyKey key = new IdempotencyKey("key-" + java.util.UUID.randomUUID());
        Payment first = Payment.create(PaymentId.newId(), Money.of("10", "EUR"), "tok", null, T0);
        Payment second = Payment.create(PaymentId.newId(), Money.of("10", "EUR"), "tok", null, T0);

        boolean firstStored = QuarkusTransaction.requiringNew().call(() -> repository.addIfKeyIsNew(first, key, "fp"));
        boolean secondStored = QuarkusTransaction.requiringNew().call(() -> repository.addIfKeyIsNew(second, key, "fp"));

        assertThat(firstStored).isTrue();
        assertThat(secondStored).isFalse();
        assertThat(QuarkusTransaction.requiringNew().call(() -> repository.findById(second.id()))).isEmpty();
        assertThat(QuarkusTransaction.requiringNew().call(() -> repository.findByIdempotencyKey(key)))
                .get().extracting(k -> k.payment().id()).isEqualTo(first.id());
    }

    /**
     * The real race, made deterministic: the first transaction has inserted the key but not committed.
     * The second insert must wait for it, then report that the key is taken. Not throw, not insert.
     */
    @Test
    void a_concurrent_insert_with_the_same_key_waits_for_the_first_and_then_loses() throws Exception {
        IdempotencyKey key = new IdempotencyKey("race-" + java.util.UUID.randomUUID());
        Payment first = Payment.create(PaymentId.newId(), Money.of("10", "EUR"), "tok", null, T0);
        Payment second = Payment.create(PaymentId.newId(), Money.of("10", "EUR"), "tok", null, T0);
        var firstInserted = new java.util.concurrent.CountDownLatch(1);
        var commitFirst = new java.util.concurrent.CountDownLatch(1);

        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var firstTx = pool.submit(() -> QuarkusTransaction.requiringNew().call(() -> {
                boolean stored = repository.addIfKeyIsNew(first, key, "fp");
                firstInserted.countDown();
                commitFirst.await();
                return stored;
            }));
            firstInserted.await();
            var secondTx = pool.submit(() -> QuarkusTransaction.requiringNew().call(
                    () -> repository.addIfKeyIsNew(second, key, "fp")));

            Thread.sleep(300);
            assertThat(secondTx).as("second insert should be waiting on the first one's lock").isNotDone();
            commitFirst.countDown();

            assertThat(firstTx.get()).isTrue();
            assertThat(secondTx.get()).isFalse();
        }
    }

    @Test
    void the_database_refuses_an_unknown_status_even_if_the_code_has_a_bug() {
        assertThatThrownBy(() -> QuarkusTransaction.requiringNew().run(() -> em.createNativeQuery("""
                INSERT INTO payment (id, amount, currency, payment_method_token, status, created_at, updated_at)
                VALUES (gen_random_uuid(), 10, 'EUR', 'tok', 'MAYBE', now(), now())
                """).executeUpdate()))
                .hasStackTraceContaining("payment_status_known");
    }

    private void store(Payment payment) {
        QuarkusTransaction.requiringNew().run(() -> repository.addIfKeyIsNew(
                payment, new IdempotencyKey(java.util.UUID.randomUUID().toString()), "fp"));
    }

    @Test
    void the_external_reference_is_stored_and_comes_back() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        Payment payment = Payment.create(PaymentId.newId(), Money.of("9.99", "EUR"), "tok_visa", ref, T0);
        store(payment);

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(payment.id())).orElseThrow();

        assertThat(loaded.externalReference()).isEqualTo(ref);
    }

    @Test
    void lookup_by_reference_is_newest_first_pages_cleanly_and_matches_the_whole_reference_only() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        Payment oldest = Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", ref, T0);
        Payment middle = Payment.create(PaymentId.newId(), Money.of("2", "EUR"), "tok", ref, T0.plusSeconds(10));
        Payment newest = Payment.create(PaymentId.newId(), Money.of("3", "EUR"), "tok", ref, T0.plusSeconds(20));
        Payment longerRef = Payment.create(PaymentId.newId(), Money.of("4", "EUR"), "tok", ref + "0", T0.plusSeconds(30));
        Payment noRef = Payment.create(PaymentId.newId(), Money.of("5", "EUR"), "tok", null, T0.plusSeconds(40));
        // Stored out of order on purpose: the order must come from the query, not from the insert order.
        store(middle);
        store(newest);
        store(oldest);
        store(longerRef);
        store(noRef);

        var firstPage = QuarkusTransaction.requiringNew().call(() -> repository.search(PaymentFilter.byReference(ref), 0, 2));
        var secondPage = QuarkusTransaction.requiringNew().call(() -> repository.search(PaymentFilter.byReference(ref), 2, 2));
        var all = QuarkusTransaction.requiringNew().call(() -> repository.search(PaymentFilter.byReference(ref), 0, 10));

        assertThat(firstPage).extracting(Payment::id).containsExactly(newest.id(), middle.id());
        assertThat(secondPage).extracting(Payment::id).containsExactly(oldest.id());
        assertThat(all).hasSize(3).extracting(Payment::id).doesNotContain(longerRef.id(), noRef.id());
    }

    @Test
    void two_payments_may_share_a_reference() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        store(Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", ref, T0));
        store(Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", ref, T0));

        assertThat(QuarkusTransaction.requiringNew().call(() -> repository.search(PaymentFilter.byReference(ref), 0, 10))).hasSize(2);
    }

    @Test
    void a_date_range_is_inclusive_at_the_start_exclusive_at_the_end_and_newest_first() {
        // A window in the far future that no other test uses, different on every run.
        Instant base = Instant.parse("2040-01-01T00:00:00Z")
                .plusSeconds(Math.floorMod(java.util.UUID.randomUUID().getMostSignificantBits(), 100_000_000L) * 100);
        Payment atStart = Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", null, base);
        Payment inside = Payment.create(PaymentId.newId(), Money.of("2", "EUR"), "tok", null, base.plusSeconds(50));
        Payment atEnd = Payment.create(PaymentId.newId(), Money.of("3", "EUR"), "tok", null, base.plusSeconds(100));
        Payment before = Payment.create(PaymentId.newId(), Money.of("4", "EUR"), "tok", null, base.minusSeconds(1));
        store(inside);
        store(atEnd);
        store(before);
        store(atStart);

        var window = QuarkusTransaction.requiringNew().call(() ->
                repository.search(new PaymentFilter(null, base, base.plusSeconds(100)), 0, 10));

        assertThat(window).extracting(Payment::id).containsExactly(inside.id(), atStart.id());
    }

    @Test
    void a_reference_and_a_range_have_to_match_together() {
        Instant base = Instant.parse("2041-01-01T00:00:00Z")
                .plusSeconds(Math.floorMod(java.util.UUID.randomUUID().getMostSignificantBits(), 100_000_000L) * 100);
        String ref = "ORD-" + java.util.UUID.randomUUID();
        Payment match = Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", ref, base.plusSeconds(10));
        Payment outsideRange = Payment.create(PaymentId.newId(), Money.of("2", "EUR"), "tok", ref, base.plusSeconds(500));
        Payment otherRef = Payment.create(PaymentId.newId(), Money.of("3", "EUR"), "tok", ref + "X", base.plusSeconds(10));
        store(match);
        store(outsideRange);
        store(otherRef);

        var found = QuarkusTransaction.requiringNew().call(() ->
                repository.search(new PaymentFilter(ref, base, base.plusSeconds(100)), 0, 10));

        assertThat(found).extracting(Payment::id).containsExactly(match.id());
    }

    @Test
    void the_conversion_is_stored_and_comes_back_and_a_payment_without_one_stays_without() {
        Payment converted = Payment.create(PaymentId.newId(), Money.of("110.00", "USD"), "tok", null, T0);
        converted.recordConversion(new com.webyildirim.payment.domain.Conversion(
                Money.of("100.00", "EUR"), new java.math.BigDecimal("0.909090909091"), java.time.LocalDate.of(2026, 11, 27)));
        Payment plain = Payment.create(PaymentId.newId(), Money.of("5.00", "EUR"), "tok", null, T0);
        store(converted);
        store(plain);

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(converted.id())).orElseThrow();
        Payment loadedPlain = QuarkusTransaction.requiringNew().call(() -> repository.findById(plain.id())).orElseThrow();

        assertThat(loaded.conversion().amountInDefault()).isEqualTo(Money.of("100.00", "EUR"));
        assertThat(loaded.conversion().rate()).isEqualByComparingTo("0.909090909091");
        assertThat(loaded.conversion().rateDate()).isEqualTo(java.time.LocalDate.of(2026, 11, 27));
        assertThat(loadedPlain.conversion()).isNull();
    }

    @Test
    void the_database_refuses_a_half_written_conversion() {
        Payment payment = Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", null, T0);
        store(payment);

        assertThatThrownBy(() -> QuarkusTransaction.requiringNew().run(() -> em.createNativeQuery(
                        "UPDATE payment SET default_currency = 'EUR' WHERE id = :id")
                .setParameter("id", payment.id().value()).executeUpdate()))
                .hasMessageContaining("payment_conversion_complete");
    }
}
