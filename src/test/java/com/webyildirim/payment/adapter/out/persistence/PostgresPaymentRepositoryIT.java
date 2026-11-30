package com.webyildirim.payment.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
        Payment payment = Payment.create(PaymentId.newId(), Money.of("1234.56", "EUR"), "tok_visa", T0);
        QuarkusTransaction.requiringNew().run(() -> repository.save(payment));

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(payment.id())).orElseThrow();

        assertThat(loaded.amount()).isEqualTo(Money.of("1234.56", "EUR"));
        assertThat(loaded.amount().amount()).hasToString("1234.56");
        assertThat(loaded.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(loaded.paymentMethodToken()).isEqualTo("tok_visa");
        assertThat(loaded.createdAt()).isEqualTo(T0);
    }

    @Test
    void a_status_change_is_stored() {
        Payment payment = Payment.create(PaymentId.newId(), Money.of("5", "JPY"), "tok", T0);
        QuarkusTransaction.requiringNew().run(() -> repository.save(payment));

        QuarkusTransaction.requiringNew().run(() -> {
            Payment p = repository.findById(payment.id()).orElseThrow();
            p.markDeclined("insufficient_funds", T0.plusSeconds(1));
            repository.save(p);
        });

        Payment loaded = QuarkusTransaction.requiringNew().call(() -> repository.findById(payment.id())).orElseThrow();
        assertThat(loaded.status()).isEqualTo(PaymentStatus.DECLINED);
        assertThat(loaded.failureReason()).isEqualTo("insufficient_funds");
    }

    @Test
    void the_database_refuses_an_unknown_status_even_if_the_code_has_a_bug() {
        assertThatThrownBy(() -> QuarkusTransaction.requiringNew().run(() -> em.createNativeQuery("""
                INSERT INTO payment (id, amount, currency, payment_method_token, status, created_at, updated_at)
                VALUES (gen_random_uuid(), 10, 'EUR', 'tok', 'MAYBE', now(), now())
                """).executeUpdate()))
                .hasStackTraceContaining("payment_status_known");
    }
}
