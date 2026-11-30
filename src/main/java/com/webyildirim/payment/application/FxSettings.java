package com.webyildirim.payment.application;

import java.time.Duration;
import java.util.Currency;

/**
 * @param defaultCurrency the currency every payment is also expressed in, for reporting
 * @param maxAge how old the rates may be before they are not used. The central bank publishes on working days,
 *               so a weekend needs three days; the default leaves one day of slack.
 */
public record FxSettings(Currency defaultCurrency, Duration maxAge) {}
