package com.webyildirim.payment.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What a payment was worth in the default currency at the moment it was created. A snapshot for reporting:
 * it is never recomputed, so the figure a merchant saw on the day stays the figure.
 *
 * @param amountInDefault the amount in the default currency, rounded half to even
 * @param rate how many units of the default currency one unit of the payment's currency was worth
 * @param rateDate the day the rates were published
 */
public record Conversion(Money amountInDefault, BigDecimal rate, LocalDate rateDate) {

    public Conversion {
        Objects.requireNonNull(amountInDefault, "amountInDefault");
        Objects.requireNonNull(rateDate, "rateDate");
        if (Objects.requireNonNull(rate, "rate").signum() <= 0) {
            throw new IllegalArgumentException("A rate must be above zero, got " + rate);
        }
    }
}
