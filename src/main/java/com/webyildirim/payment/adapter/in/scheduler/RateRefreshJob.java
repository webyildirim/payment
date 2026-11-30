package com.webyildirim.payment.adapter.in.scheduler;

import com.webyildirim.payment.application.ExchangeRates;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Refreshes the exchange rates on a timer. The first run comes a few seconds after start, so a slow
 * rate source never delays the service; payments created before it has run simply have no conversion.
 */
@ApplicationScoped
class RateRefreshJob {

    private final ExchangeRates rates;

    RateRefreshJob(ExchangeRates rates) {
        this.rates = rates;
    }

    @Scheduled(every = "${payment.fx.refresh-interval}", delayed = "2s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void refresh() {
        rates.refresh();
    }
}
