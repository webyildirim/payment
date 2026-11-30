package com.webyildirim.payment.application.port;

import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.PaymentId;

/**
 * The card processor, seen from the application. One adapter per real provider.
 *
 * <p>Every call carries our payment id as the provider side idempotency reference. Calling twice with the
 * same id must not charge twice. That is what makes it safe to retry when we did not hear back.
 */
public interface PaymentProvider {

    /**
     * @throws ProviderUnavailableException when we do not know what happened (timeout, 5xx, connection reset).
     *         The caller retries later with the same payment id.
     */
    Outcome charge(ChargeRequest request);

    /** Same contract as {@link #charge}. */
    Outcome refund(RefundRequest request);

    record ChargeRequest(PaymentId paymentId, Money amount, String paymentMethodToken) {}

    record RefundRequest(PaymentId paymentId, Money amount, String providerReference) {}

    /** What the provider decided. Not knowing is not an outcome; that is the exception. */
    sealed interface Outcome {

        record Approved(String providerReference) implements Outcome {}

        record Rejected(String reason) implements Outcome {}
    }
}
