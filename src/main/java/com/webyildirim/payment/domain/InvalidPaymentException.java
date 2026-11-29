package com.webyildirim.payment.domain;

/** A payment or an amount that breaks a domain rule. The message is safe to show to a client. */
public class InvalidPaymentException extends IllegalArgumentException {

    public InvalidPaymentException(String message) {
        super(message);
    }
}
