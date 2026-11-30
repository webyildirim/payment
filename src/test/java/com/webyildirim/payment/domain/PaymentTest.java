package com.webyildirim.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(5);

    private static Payment newPayment() {
        return Payment.create(PaymentId.newId(), Money.of("25.00", "EUR"), "tok_visa", null, T0);
    }

    @Test
    void a_new_payment_waits_for_the_provider() {
        Payment payment = newPayment();
        assertThat(payment.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.createdAt()).isEqualTo(T0);
    }

    @Test
    void zero_or_negative_amounts_are_not_payments() {
        assertThatThrownBy(() -> Payment.create(PaymentId.newId(), Money.of("0", "EUR"), "tok", null, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create(PaymentId.newId(), Money.of("-1", "EUR"), "tok", null, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void success_keeps_the_provider_reference() {
        Payment payment = newPayment();
        payment.markSucceeded("prov-123", T1);
        assertThat(payment.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.providerReference()).isEqualTo("prov-123");
        assertThat(payment.updatedAt()).isEqualTo(T1);
    }

    @Test
    void a_declined_payment_cannot_be_refunded() {
        Payment payment = newPayment();
        payment.markDeclined("insufficient_funds", T1);

        assertThatThrownBy(() -> payment.requestRefund(T1))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessageContaining("DECLINED to REFUND_PENDING");
        assertThat(payment.status()).isEqualTo(PaymentStatus.DECLINED);
    }

    @Test
    void a_pending_payment_cannot_be_refunded() {
        Payment payment = newPayment();
        assertThatThrownBy(() -> payment.requestRefund(T1)).isInstanceOf(IllegalTransitionException.class);
    }

    @Test
    void a_rejected_refund_puts_the_payment_back_to_succeeded_with_the_reason() {
        Payment payment = newPayment();
        payment.markSucceeded("prov-1", T1);
        payment.requestRefund(T1);
        payment.markRefundRejected("refund_window_closed", T1);

        assertThat(payment.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.failureReason()).isEqualTo("refund_window_closed");
    }

    @Test
    void the_full_refund_path() {
        Payment payment = newPayment();
        payment.markSucceeded("prov-1", T1);
        payment.requestRefund(T1);
        payment.markRefunded(T1);
        assertThat(payment.status()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void a_payment_can_carry_the_merchants_order_reference() {
        Payment payment = Payment.create(PaymentId.newId(), Money.of("25.00", "EUR"), "tok_visa", "ORD-2026-0001", T0);

        assertThat(payment.externalReference()).isEqualTo("ORD-2026-0001");
        assertThat(newPayment().externalReference()).isNull();
    }

    @Test
    void an_external_reference_must_be_1_to_100_printable_ascii_characters() {
        for (String bad : new String[] {"", " ", "has space", "tab\there", "caf\u00e9", "x".repeat(101)}) {
            assertThatThrownBy(() -> Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", bad, T0))
                    .as("reference [%s]", bad)
                    .isInstanceOf(InvalidPaymentException.class);
        }
        assertThat(Payment.create(PaymentId.newId(), Money.of("1", "EUR"), "tok", "x".repeat(100), T0).externalReference())
                .hasSize(100);
    }
}
