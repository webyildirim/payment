package com.webyildirim.payment.config;

import com.webyildirim.payment.application.RelaySettings;
import io.smallrye.config.ConfigMapping;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;

@ConfigMapping(prefix = "payment.relay")
interface RelayConfig {

    /** How often the poller runs. Read by OutboxPoller's @Scheduled expression; declared here so it is validated. */
    Duration interval();

    int batchSize();

    Duration lease();

    Duration firstRetryDelay();

    Duration maxRetryDelay();

    int maxAttempts();

    /** Hands the settings to the application as a plain record, so it does not depend on the config library. */
    class Producer {

        @Produces
        @Singleton
        RelaySettings relaySettings(RelayConfig config) {
            return new RelaySettings(config.batchSize(), config.lease(), config.firstRetryDelay(),
                    config.maxRetryDelay(), config.maxAttempts());
        }
    }
}
