package com.webyildirim.payment.adapter.out.provider.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.webyildirim.payment.application.port.PaymentProvider.ChargeRequest;
import com.webyildirim.payment.application.port.PaymentProvider.Outcome;
import com.webyildirim.payment.application.port.PaymentProvider.RefundRequest;
import com.webyildirim.payment.application.port.ProviderUnavailableException;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.PaymentId;
import org.junit.jupiter.api.Test;

class SandboxPaymentProviderTest {

    private final SandboxPaymentProvider provider = new SandboxPaymentProvider();
    private final Money amount = Money.of("10.00", "EUR");

    private Outcome charge(PaymentId id, String token) {
        return provider.charge(new ChargeRequest(id, amount, token));
    }

    @Test
    void an_ordinary_token_is_approved() {
        assertThat(charge(PaymentId.newId(), "tok_visa")).isInstanceOf(Outcome.Approved.class);
    }

    @Test
    void charging_the_same_payment_twice_gives_the_same_reference() {
        PaymentId id = PaymentId.newId();
        assertThat(charge(id, "tok_visa")).isEqualTo(charge(id, "tok_visa"));
    }

    @Test
    void the_decline_token_is_rejected() {
        assertThat(charge(PaymentId.newId(), "tok_decline")).isEqualTo(new Outcome.Rejected("card_declined"));
    }

    @Test
    void the_unavailable_token_never_answers() {
        PaymentId id = PaymentId.newId();
        assertThatThrownBy(() -> charge(id, "tok_unavailable")).isInstanceOf(ProviderUnavailableException.class);
        assertThatThrownBy(() -> charge(id, "tok_unavailable")).isInstanceOf(ProviderUnavailableException.class);
    }

    @Test
    void the_flaky_token_answers_on_the_second_try() {
        PaymentId id = PaymentId.newId();
        assertThatThrownBy(() -> charge(id, "tok_flaky")).isInstanceOf(ProviderUnavailableException.class);
        assertThat(charge(id, "tok_flaky")).isInstanceOf(Outcome.Approved.class);
    }

    @Test
    void a_refund_needs_an_approved_charge() {
        PaymentId declined = PaymentId.newId();
        charge(declined, "tok_decline");
        assertThat(provider.refund(new RefundRequest(declined, amount, null))).isInstanceOf(Outcome.Rejected.class);

        PaymentId approved = PaymentId.newId();
        Outcome.Approved charged = (Outcome.Approved) charge(approved, "tok_visa");
        assertThat(provider.refund(new RefundRequest(approved, amount, charged.providerReference())))
                .isInstanceOf(Outcome.Approved.class);
    }

    @Test
    void the_refund_reject_token_is_charged_but_not_refunded() {
        PaymentId id = PaymentId.newId();
        Outcome.Approved charged = (Outcome.Approved) charge(id, "tok_refund_reject");
        assertThat(provider.refund(new RefundRequest(id, amount, charged.providerReference())))
                .isEqualTo(new Outcome.Rejected("refund_not_allowed"));
    }
}
