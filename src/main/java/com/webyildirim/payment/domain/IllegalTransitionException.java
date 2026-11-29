package com.webyildirim.payment.domain;

public class IllegalTransitionException extends RuntimeException {

    private final PaymentStatus from;
    private final PaymentStatus to;

    public IllegalTransitionException(PaymentId id, PaymentStatus from, PaymentStatus to) {
        super("Payment " + id + " cannot move from " + from + " to " + to);
        this.from = from;
        this.to = to;
    }

    public PaymentStatus from() {
        return from;
    }

    public PaymentStatus to() {
        return to;
    }
}
