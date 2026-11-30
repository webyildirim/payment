package com.webyildirim.payment.application;

import java.util.Objects;

/**
 * The key a client sends with a create request so that sending it twice does not charge twice.
 * Any printable ASCII up to 100 characters. A UUID per attempt is the usual choice.
 */
public record IdempotencyKey(String value) {

    public static final int MAX_LENGTH = 100;

    public IdempotencyKey {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty() || value.length() > MAX_LENGTH || !value.chars().allMatch(c -> c >= 0x21 && c <= 0x7e)) {
            throw new InvalidIdempotencyKeyException(
                    "Idempotency-Key must be 1 to " + MAX_LENGTH + " printable ASCII characters");
        }
    }
}
