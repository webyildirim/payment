package com.webyildirim.payment.application;

import java.time.Duration;

/**
 * How the outbox relay behaves.
 *
 * @param lease how long a claimed task is ours. Must be longer than the slowest provider call.
 * @param firstRetryDelay the wait after the first failed attempt. It doubles each time, up to {@code maxRetryDelay}.
 * @param maxAttempts after this many attempts without an answer the task is marked dead.
 */
public record RelaySettings(int batchSize, Duration lease, Duration firstRetryDelay, Duration maxRetryDelay, int maxAttempts) {

    /** The wait before attempt number {@code attemptsSoFar + 1}. */
    Duration retryDelay(int attemptsSoFar) {
        int doublings = Math.min(attemptsSoFar - 1, 30);
        Duration delay = firstRetryDelay.multipliedBy(1L << doublings);
        return delay.compareTo(maxRetryDelay) > 0 ? maxRetryDelay : delay;
    }
}
