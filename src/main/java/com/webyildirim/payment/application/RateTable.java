package com.webyildirim.payment.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Map;

/**
 * One day's reference rates, in the form central banks publish them: how many units of each currency one
 * euro buys. The euro itself is not in the map, its rate is 1.
 */
public record RateTable(LocalDate date, Map<Currency, BigDecimal> perEuro) {

    public RateTable {
        perEuro = Map.copyOf(perEuro);
    }
}
