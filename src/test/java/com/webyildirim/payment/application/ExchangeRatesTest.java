package com.webyildirim.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.webyildirim.payment.application.port.RateSource;
import com.webyildirim.payment.domain.Conversion;
import com.webyildirim.payment.domain.Money;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ExchangeRatesTest {

    /** Rates published on Friday 2026-11-27. */
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-28T10:00:00Z"));
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private ExchangeRates rates(String defaultCurrency) {
        ExchangeRates rates = new ExchangeRates(() -> TestRates.TABLE, TestRates.settings(defaultCurrency), clock, meters);
        rates.refresh();
        return rates;
    }

    private static Conversion convert(ExchangeRates rates, String amount, String currency) {
        return rates.convert(Money.of(amount, currency)).orElseThrow();
    }

    @Test
    void a_foreign_currency_is_divided_by_its_rate_to_get_euros() {
        Conversion usd = convert(rates("EUR"), "110.00", "USD");
        assertThat(usd.amountInDefault()).isEqualTo(Money.of("100.00", "EUR"));
        assertThat(usd.rate()).isEqualByComparingTo("0.909090909091");

        Conversion yen = convert(rates("EUR"), "1000", "JPY");
        assertThat(yen.amountInDefault()).isEqualTo(Money.of("6.25", "EUR"));
        assertThat(yen.rate()).isEqualByComparingTo("0.00625");
    }

    @Test
    void euros_in_euros_is_rate_one() {
        Conversion eur = convert(rates("EUR"), "42.50", "EUR");
        assertThat(eur.rate()).isEqualByComparingTo("1");
        assertThat(eur.amountInDefault()).isEqualTo(Money.of("42.50", "EUR"));
    }

    @Test
    void a_default_currency_other_than_euro_goes_through_the_euro() {
        assertThat(convert(rates("USD"), "10.00", "EUR").amountInDefault()).isEqualTo(Money.of("11.00", "USD"));
        // GBP to USD: 10.00 x (1.10 / 0.85) = 12.941..., rounded to cents.
        assertThat(convert(rates("USD"), "10.00", "GBP").amountInDefault()).isEqualTo(Money.of("12.94", "USD"));
    }

    @Test
    void the_result_is_rounded_to_the_scale_of_the_default_currency_half_to_even() {
        // USD to JPY: 1.00 x (160 / 1.10) = 145.45..., yen have no decimals.
        assertThat(convert(rates("JPY"), "1.00", "USD").amountInDefault()).isEqualTo(Money.of("145", "JPY"));
        // 0.025 of a euro cannot be asked for, but the rounding rule is half to even: 2.5 -> 2, 3.5 -> 4.
        assertThat(Money.rounded(new java.math.BigDecimal("2.5"), java.util.Currency.getInstance("JPY")).amount()).hasToString("2");
        assertThat(Money.rounded(new java.math.BigDecimal("3.5"), java.util.Currency.getInstance("JPY")).amount()).hasToString("4");
    }

    @Test
    void the_stored_rate_and_amount_agree() {
        Conversion c = convert(rates("EUR"), "123.45", "USD");
        // amount x rate gives the converted amount back, so a reader can check the figures against each other.
        assertThat(Money.rounded(new java.math.BigDecimal("123.45").multiply(c.rate()), c.amountInDefault().currency()))
                .isEqualTo(c.amountInDefault());
    }

    @Test
    void a_currency_the_rates_do_not_cover_has_no_conversion() {
        assertThat(rates("EUR").convert(Money.of("10.00", "CHF"))).isEmpty();
    }

    @Test
    void before_the_first_refresh_there_is_nothing_to_convert_with() {
        ExchangeRates never = new ExchangeRates(() -> TestRates.TABLE, TestRates.settings("EUR"), clock, meters);
        assertThat(never.convert(Money.of("10.00", "USD"))).isEmpty();
    }

    @Test
    void rates_older_than_the_maximum_age_are_not_used_but_the_last_day_still_is() {
        ExchangeRates rates = rates("EUR");
        clock.advance(java.time.Duration.ofDays(3)); // 2026-12-01: the rates are 4 days old, still allowed
        assertThat(rates.convert(Money.of("10.00", "USD"))).isPresent();
        clock.advance(java.time.Duration.ofDays(1)); // 2026-12-02: 5 days old
        assertThat(rates.convert(Money.of("10.00", "USD"))).isEmpty();
    }

    @Test
    void a_failed_refresh_keeps_the_old_rates_and_is_counted() {
        AtomicBoolean fail = new AtomicBoolean();
        RateSource flaky = () -> {
            if (fail.get()) {
                throw new RateSource.RateSourceException("the bank is down");
            }
            return TestRates.TABLE;
        };
        ExchangeRates rates = new ExchangeRates(flaky, TestRates.settings("EUR"), clock, meters);
        rates.refresh();
        fail.set(true);

        rates.refresh();

        assertThat(rates.convert(Money.of("110.00", "USD"))).isPresent();
        assertThat(meters.get("payment.fx.refresh").tag("result", "failure").counter().count()).isEqualTo(1.0);
        assertThat(meters.get("payment.fx.refresh").tag("result", "success").counter().count()).isEqualTo(1.0);
    }

    @Test
    void conversions_are_counted_by_outcome() {
        ExchangeRates rates = rates("EUR");
        rates.convert(Money.of("10.00", "USD"));
        rates.convert(Money.of("10.00", "CHF"));

        assertThat(meters.get("payment.fx.conversion").tag("result", "converted").counter().count()).isEqualTo(1.0);
        assertThat(meters.get("payment.fx.conversion").tag("result", "unavailable").counter().count()).isEqualTo(1.0);
    }
}
