package com.webyildirim.payment.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A payment and the rules for changing it. Plain Java, no framework.
 *
 * <p>Status only changes through the methods below, and each of them goes through
 * {@link PaymentStatus#canMoveTo}. There is no public status setter.
 */
public final class Payment {

    private final PaymentId id;
    private final Money amount;
    private final String paymentMethodToken;
    private final String externalReference;
    private Conversion conversion;
    private final Instant createdAt;
    private PaymentStatus status;
    private String providerReference;
    private String failureReason;
    private Instant updatedAt;

    private Payment(PaymentId id, Money amount, String paymentMethodToken, String externalReference, Conversion conversion, PaymentStatus status,
                    String providerReference, String failureReason, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.paymentMethodToken = Objects.requireNonNull(paymentMethodToken, "paymentMethodToken");
        this.externalReference = externalReference;
        this.conversion = conversion;
        this.status = Objects.requireNonNull(status, "status");
        this.providerReference = providerReference;
        this.failureReason = failureReason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /**
     * A new payment waiting for the provider.
     *
     * @param paymentMethodToken an opaque token from the provider's card form. Card numbers never reach this service.
     * @param externalReference the merchant's own reference, usually an order number, or null. Not unique:
     *                          one order can have several payment attempts. See ADR-0007.
     */
    public static Payment create(PaymentId id, Money amount, String paymentMethodToken, String externalReference, Instant now) {
        if (!amount.isPositive()) {
            throw new InvalidPaymentException("A payment amount must be above zero, got " + amount);
        }
        if (paymentMethodToken == null || paymentMethodToken.isBlank()) {
            throw new InvalidPaymentException("A payment needs a payment method token");
        }
        if (externalReference != null && !isValidExternalReference(externalReference)) {
            throw new InvalidPaymentException("The external reference must be 1 to " + MAX_EXTERNAL_REFERENCE_LENGTH
                    + " printable ASCII characters");
        }
        return new Payment(id, amount, paymentMethodToken, externalReference, null, PaymentStatus.PENDING, null, null, now, now);
    }

    public static final int MAX_EXTERNAL_REFERENCE_LENGTH = 100;

    /** Printable ASCII without spaces, 1 to 100 characters: what a merchant's order number looks like. */
    public static boolean isValidExternalReference(String value) {
        return !value.isEmpty() && value.length() <= MAX_EXTERNAL_REFERENCE_LENGTH
                && value.chars().allMatch(c -> c >= 0x21 && c <= 0x7e);
    }

    /** Rebuilds a payment from storage. Does not validate transitions: what is stored already happened. */
    public static Payment restore(PaymentId id, Money amount, String paymentMethodToken, String externalReference,
                                  Conversion conversion, PaymentStatus status, String providerReference, String failureReason,
                                  Instant createdAt, Instant updatedAt) {
        return new Payment(id, amount, paymentMethodToken, externalReference, conversion, status, providerReference, failureReason, createdAt, updatedAt);
    }

    /** Records what the amount was worth in the default currency. Done once, when the payment is created. */
    public void recordConversion(Conversion conversion) {
        if (this.conversion != null) {
            throw new IllegalStateException("The conversion of payment " + id + " was already recorded");
        }
        this.conversion = Objects.requireNonNull(conversion, "conversion");
    }

    public void markSucceeded(String providerReference, Instant now) {
        moveTo(PaymentStatus.SUCCEEDED, now);
        this.providerReference = Objects.requireNonNull(providerReference, "providerReference");
        this.failureReason = null;
    }

    public void markDeclined(String reason, Instant now) {
        moveTo(PaymentStatus.DECLINED, now);
        this.failureReason = reason;
    }

    public void requestRefund(Instant now) {
        moveTo(PaymentStatus.REFUND_PENDING, now);
    }

    public void markRefunded(Instant now) {
        moveTo(PaymentStatus.REFUNDED, now);
    }

    /** The provider said no to the refund. The money stays with the merchant and we keep the reason. */
    public void markRefundRejected(String reason, Instant now) {
        moveTo(PaymentStatus.SUCCEEDED, now);
        this.failureReason = reason;
    }

    private void moveTo(PaymentStatus target, Instant now) {
        if (!status.canMoveTo(target)) {
            throw new IllegalTransitionException(id, status, target);
        }
        this.status = target;
        this.updatedAt = now;
    }

    public PaymentId id() { return id; }
    public Money amount() { return amount; }
    public String paymentMethodToken() { return paymentMethodToken; }
    public String externalReference() { return externalReference; }
    /** What the amount was worth in the default currency when the payment was created, or null if no rate was available. */
    public Conversion conversion() { return conversion; }
    public PaymentStatus status() { return status; }
    public String providerReference() { return providerReference; }
    public String failureReason() { return failureReason; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
}
