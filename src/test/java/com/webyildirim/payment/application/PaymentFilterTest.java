package com.webyildirim.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentFilterTest {

    private static final Instant T0 = Instant.parse("2026-11-30T00:00:00Z");

    @Test
    void a_filter_with_nothing_in_it_is_refused() {
        assertThatThrownBy(() -> new PaymentFilter(null, null, null))
                .isInstanceOf(InvalidSearchException.class)
                .extracting(e -> ((InvalidSearchException) e).field()).isEqualTo("filter");
    }

    @Test
    void any_one_part_is_enough_and_all_three_together_are_fine() {
        assertThatCode(() -> new PaymentFilter("ORD-1", null, null)).doesNotThrowAnyException();
        assertThatCode(() -> new PaymentFilter(null, T0, null)).doesNotThrowAnyException();
        assertThatCode(() -> new PaymentFilter(null, null, T0)).doesNotThrowAnyException();
        assertThatCode(() -> new PaymentFilter("ORD-1", T0, T0.plusSeconds(1))).doesNotThrowAnyException();
    }

    @Test
    void the_end_must_be_after_the_start_and_an_empty_range_is_refused_too() {
        for (Instant to : new Instant[] {T0, T0.minusSeconds(1)}) {
            assertThatThrownBy(() -> new PaymentFilter(null, T0, to))
                    .isInstanceOf(InvalidSearchException.class)
                    .extracting(e -> ((InvalidSearchException) e).field()).isEqualTo("createdTo");
        }
    }

    @Test
    void a_reference_that_could_never_match_is_refused_instead_of_returning_an_empty_page() {
        for (String bad : new String[] {"", "has space", "x".repeat(101)}) {
            assertThatThrownBy(() -> PaymentFilter.byReference(bad))
                    .as("reference [%s]", bad)
                    .isInstanceOf(InvalidSearchException.class)
                    .extracting(e -> ((InvalidSearchException) e).field()).isEqualTo("externalReference");
        }
        assertThat(PaymentFilter.byReference("ORD-1").createdFrom()).isNull();
    }
}
