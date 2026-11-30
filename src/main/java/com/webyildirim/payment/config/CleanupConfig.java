package com.webyildirim.payment.config;

import com.webyildirim.payment.application.CleanupSettings;
import io.smallrye.config.ConfigMapping;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;

@ConfigMapping(prefix = "payment.cleanup")
interface CleanupConfig {

    /** How often the cleanup runs. Read by the job's @Scheduled expression; declared here so it is validated. */
    Duration interval();

    Duration outboxRetention();

    int batchSize();

    class Producer {

        @Produces
        @Singleton
        CleanupSettings cleanupSettings(CleanupConfig config) {
            return new CleanupSettings(config.outboxRetention(), config.batchSize());
        }
    }
}
