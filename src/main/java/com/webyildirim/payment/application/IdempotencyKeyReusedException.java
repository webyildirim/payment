package com.webyildirim.payment.application;

/** The same key came back with a different request. That is a client bug, and we refuse to guess. */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException(IdempotencyKey key) {
        super("Idempotency-Key " + key.value() + " was already used with a different request");
    }
}
