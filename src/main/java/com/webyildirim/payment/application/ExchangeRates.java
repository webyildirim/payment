package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.RateSource;
import com.webyildirim.payment.domain.Conversion;
import com.webyildirim.payment.domain.Money;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Turns an amount into the default currency with the latest rates it has. Rates are kept in memory and
 * refreshed on a timer; a failed refresh keeps the old rates. When there are no usable rates the answer is
 * empty and the payment is stored without a conversion: a payment never fails because of a rate (ADR-0010).
 */
@ApplicationScoped
public class ExchangeRates {

    private static final Logger LOG = System.getLogger(ExchangeRates.class.getName());

    /** Twelve decimals: the rate of a small currency against a big one (yen to euro) still has many significant digits. */
    static final int RATE_SCALE = 12;

    private final RateSource source;
    private final FxSettings settings;
    private final Clock clock;
    private final MeterRegistry meters;
    private final AtomicReference<RateTable> table = new AtomicReference<>();

    public ExchangeRates(RateSource source, FxSettings settings, Clock clock, MeterRegistry meters) {
        this.source = source;
        this.settings = settings;
        this.clock = clock;
        this.meters = meters;
    }

    /** Fetches fresh rates. If that fails, the old ones stay and the failure is counted and logged. */
    public void refresh() {
        try {
            RateTable fetched = source.fetch();
            table.set(fetched);
            meters.counter("payment.fx.refresh", "result", "success").increment();
            LOG.log(Level.INFO, "Exchange rates refreshed: {0} currencies, published {1}", fetched.perEuro().size(), fetched.date());
        } catch (RuntimeException e) {
            meters.counter("payment.fx.refresh", "result", "failure").increment();
            LOG.log(Level.WARNING, "Could not refresh exchange rates, keeping the old ones", e);
        }
    }

    public Currency defaultCurrency() {
        return settings.defaultCurrency();
    }

    /**
     * The amount in the default currency, or empty when there is no usable rate: no rates yet, rates older
     * than the maximum age, or a currency the rates do not cover.
     */
    public Optional<Conversion> convert(Money amount) {
        RateTable rates = table.get();
        if (rates == null || rates.date().isBefore(LocalDate.now(clock).minusDays(settings.maxAge().toDays()))) {
            return unavailable();
        }
        BigDecimal from = perEuro(rates, amount.currency());
        BigDecimal to = perEuro(rates, settings.defaultCurrency());
        if (from == null || to == null) {
            return unavailable();
        }
        // The rate is rounded first and the amount is computed from the rounded rate, so that the two stored
        // figures agree: amount x rate gives the converted amount again.
        BigDecimal rate = to.divide(from, RATE_SCALE, RoundingMode.HALF_EVEN);
        Money converted = Money.rounded(amount.amount().multiply(rate), settings.defaultCurrency());
        meters.counter("payment.fx.conversion", "result", "converted").increment();
        return Optional.of(new Conversion(converted, rate, rates.date()));
    }

    private Optional<Conversion> unavailable() {
        meters.counter("payment.fx.conversion", "result", "unavailable").increment();
        return Optional.empty();
    }

    private static BigDecimal perEuro(RateTable rates, Currency currency) {
        return currency.getCurrencyCode().equals("EUR") ? BigDecimal.ONE : rates.perEuro().get(currency);
    }
}
