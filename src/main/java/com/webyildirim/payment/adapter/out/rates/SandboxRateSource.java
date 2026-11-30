package com.webyildirim.payment.adapter.out.rates;

import com.webyildirim.payment.application.RateTable;
import com.webyildirim.payment.application.port.RateSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Map;

/**
 * Fixed rates that never change and never need the network, published "today". For local runs and tests, the
 * way the sandbox provider stands in for a card processor. The numbers are round on purpose so that a test
 * can compute the expected result by hand; they are not real rates.
 */
public class SandboxRateSource implements RateSource {

    private final Clock clock;

    public SandboxRateSource(Clock clock) {
        this.clock = clock;
    }

    @Override
    public RateTable fetch() {
        return new RateTable(LocalDate.now(clock), Map.of(
                Currency.getInstance("USD"), new BigDecimal("1.10"),
                Currency.getInstance("GBP"), new BigDecimal("0.85"),
                Currency.getInstance("JPY"), new BigDecimal("160"),
                Currency.getInstance("TRY"), new BigDecimal("35")));
    }
}
