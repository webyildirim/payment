package com.webyildirim.payment.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * An amount in one currency. Never a double.
 *
 * <p>The amount is stored at the currency's own scale: 10.5 EUR becomes 10.50, 1000 JPY stays 1000.
 * An amount with more decimals than the currency allows (10.505 EUR) is rejected, not rounded.
 * Silent rounding in a payment system is how a cent goes missing.
 */
public record Money(BigDecimal amount, Currency currency) {

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        int scale = currency.getDefaultFractionDigits();
        if (scale < 0) {
            throw new InvalidPaymentException(currency + " has no minor unit and cannot be used for payments");
        }
        try {
            amount = amount.setScale(scale, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new InvalidPaymentException(
                    amount.toPlainString() + " has more decimals than " + currency + " allows (" + scale + ")");
        }
    }

    public static Money of(String amount, String currencyCode) {
        Currency currency;
        try {
            currency = Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException e) {
            throw new InvalidPaymentException("Unknown currency " + currencyCode);
        }
        return new Money(new BigDecimal(amount), currency);
    }

    /**
     * An amount that was computed, not received: rounded to the currency's scale, half to even. The normal
     * constructor refuses extra decimals because a payment must never be rounded silently. A converted
     * amount has to be rounded, and it is only a figure for reporting (ADR-0010).
     */
    public static Money rounded(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(currency, "currency");
        int scale = currency.getDefaultFractionDigits();
        if (scale < 0) {
            throw new InvalidPaymentException(currency + " has no minor unit and cannot be used for payments");
        }
        return new Money(Objects.requireNonNull(amount, "amount").setScale(scale, RoundingMode.HALF_EVEN), currency);
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    /** The amount in the smallest unit of the currency, the way most provider APIs want it. */
    public long minorUnits() {
        return amount.movePointRight(currency.getDefaultFractionDigits()).longValueExact();
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency.getCurrencyCode();
    }
}
