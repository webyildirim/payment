package com.webyildirim.payment.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * The life of a payment. Every allowed move is listed here and nowhere else.
 *
 * <pre>
 *   PENDING --------> SUCCEEDED --------> REFUND_PENDING --------> REFUNDED
 *      |                  ^                     |
 *      v                  +---------------------+  (refund rejected by the provider)
 *   DECLINED
 * </pre>
 *
 * There is no FAILED state on purpose. If the provider cannot be reached, we do not know whether the
 * customer was charged, so the payment stays PENDING and the call is retried with the same
 * idempotency reference. See ADR-0005.
 */
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    DECLINED,
    REFUND_PENDING,
    REFUNDED;

    private Set<PaymentStatus> next() {
        return switch (this) {
            case PENDING -> EnumSet.of(SUCCEEDED, DECLINED);
            case SUCCEEDED -> EnumSet.of(REFUND_PENDING);
            case REFUND_PENDING -> EnumSet.of(REFUNDED, SUCCEEDED);
            case DECLINED, REFUNDED -> EnumSet.noneOf(PaymentStatus.class);
        };
    }

    public boolean canMoveTo(PaymentStatus target) {
        return next().contains(target);
    }

    public boolean isFinal() {
        return next().isEmpty();
    }
}
