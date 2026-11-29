package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.PaymentStatus;

/** A kind of provider call the outbox can carry. */
public enum Operation {
    CHARGE(PaymentStatus.PENDING),
    REFUND(PaymentStatus.REFUND_PENDING);

    private final PaymentStatus waitingStatus;

    Operation(PaymentStatus waitingStatus) {
        this.waitingStatus = waitingStatus;
    }

    /** The status a payment has while this operation is outstanding. Any other status means it was settled already. */
    public PaymentStatus waitingStatus() {
        return waitingStatus;
    }
}
