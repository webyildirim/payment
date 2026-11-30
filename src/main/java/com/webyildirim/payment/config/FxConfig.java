package com.webyildirim.payment.config;

import com.webyildirim.payment.adapter.out.rates.EcbRateSource;
import com.webyildirim.payment.adapter.out.rates.SandboxRateSource;
import com.webyildirim.payment.application.FxSettings;
import com.webyildirim.payment.application.port.RateSource;
import io.smallrye.config.ConfigMapping;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Currency;

@ConfigMapping(prefix = "payment.fx")
interface FxConfig {

    /** The currency every payment is also expressed in, for reporting. ISO 4217, for example EUR. */
    String defaultCurrency();

    /** {@code ecb} reads the European Central Bank's daily file, {@code sandbox} uses fixed rates. */
    String source();

    URI ecbUrl();

    /** How often the rates are refreshed. Read by the job's @Scheduled expression; declared here so it is validated. */
    Duration refreshInterval();

    Duration maxAge();

    class Producer {

        @Produces
        @Singleton
        FxSettings fxSettings(FxConfig config) {
            try {
                return new FxSettings(Currency.getInstance(config.defaultCurrency()), config.maxAge());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("payment.fx.default-currency must be an ISO 4217 code, got " + config.defaultCurrency(), e);
            }
        }

        @Produces
        @Singleton
        RateSource rateSource(FxConfig config, Clock clock) {
            return switch (config.source()) {
                case "ecb" -> new EcbRateSource(config.ecbUrl());
                case "sandbox" -> new SandboxRateSource(clock);
                default -> throw new IllegalStateException("payment.fx.source must be ecb or sandbox, got " + config.source());
            };
        }
    }
}
