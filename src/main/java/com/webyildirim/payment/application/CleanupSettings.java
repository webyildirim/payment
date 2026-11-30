package com.webyildirim.payment.application;

import java.time.Duration;

/**
 * @param outboxRetention how long a finished outbox task is kept. Long enough to look at what happened
 *                        last week, short enough that the table does not grow for ever.
 * @param batchSize how many rows one delete removes
 */
public record CleanupSettings(Duration outboxRetention, int batchSize) {}
