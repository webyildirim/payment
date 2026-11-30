package com.webyildirim.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void amount_is_kept_at_the_currency_scale() {
        assertThat(Money.of("10.5", "EUR").amount()).hasToString("10.50");
        assertThat(Money.of("1000", "JPY").amount()).hasToString("1000");
        assertThat(Money.of("1.250", "KWD").amount()).hasToString("1.250");
    }

    @Test
    void more_decimals_than_the_currency_allows_is_rejected_not_rounded() {
        assertThatThrownBy(() -> Money.of("10.505", "EUR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more decimals");
        assertThatThrownBy(() -> Money.of("100.5", "JPY"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trailing_zeros_beyond_the_scale_are_fine_because_nothing_is_lost() {
        assertThat(Money.of("10.500", "EUR")).isEqualTo(Money.of("10.5", "EUR"));
    }

    @Test
    void minor_units_follow_the_currency() {
        assertThat(Money.of("12.34", "EUR").minorUnits()).isEqualTo(1234);
        assertThat(Money.of("500", "JPY").minorUnits()).isEqualTo(500);
    }

    @Test
    void currencies_without_a_minor_unit_are_refused() {
        // XAU (gold) has no default fraction digits; it is not something you charge a card in.
        assertThatThrownBy(() -> Money.of("1", "XAU")).isInstanceOf(IllegalArgumentException.class);
    }
}
