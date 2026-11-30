package com.webyildirim.payment.application;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Map;

/** Exchange rates for unit tests: round numbers, so that the expected result can be worked out by hand. */
final class TestRates {

    static final RateTable TABLE = new RateTable(LocalDate.of(2026, 11, 27), Map.of(
            Currency.getInstance("USD"), new BigDecimal("1.10"),
            Currency.getInstance("GBP"), new BigDecimal("0.85"),
            Currency.getInstance("JPY"), new BigDecimal("160")));

    private TestRates() {}

    static FxSettings settings(String defaultCurrency) {
        return new FxSettings(Currency.getInstance(defaultCurrency), Duration.ofDays(4));
    }

    /** Rates that were never fetched: every conversion is empty. */
    static ExchangeRates none(Clock clock) {
        return new ExchangeRates(() -> TABLE, settings("EUR"), clock, new SimpleMeterRegistry());
    }

    static ExchangeRates loaded(Clock clock) {
        ExchangeRates rates = none(clock);
        rates.refresh();
        return rates;
    }
}
