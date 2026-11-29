package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.PaymentId;

public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(PaymentId id) {
        super("No payment with id " + id);
    }
}
