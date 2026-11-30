package com.webyildirim.payment.domain;

import static com.webyildirim.payment.domain.PaymentStatus.DECLINED;
import static com.webyildirim.payment.domain.PaymentStatus.PENDING;
import static com.webyildirim.payment.domain.PaymentStatus.REFUNDED;
import static com.webyildirim.payment.domain.PaymentStatus.REFUND_PENDING;
import static com.webyildirim.payment.domain.PaymentStatus.SUCCEEDED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks every pair of states, not only the happy path. The allowed list is written out by hand
 * here so that a change to the enum has to be made twice: once in the code, once in this table.
 */
class PaymentStatusTest {

    private record Move(PaymentStatus from, PaymentStatus to) {}

    private static final Set<Move> ALLOWED = Set.of(
            new Move(PENDING, SUCCEEDED),
            new Move(PENDING, DECLINED),
            new Move(SUCCEEDED, REFUND_PENDING),
            new Move(REFUND_PENDING, REFUNDED),
            new Move(REFUND_PENDING, SUCCEEDED));

    static Stream<Arguments> everyPair() {
        return Stream.of(PaymentStatus.values()).flatMap(from ->
                Stream.of(PaymentStatus.values()).map(to -> Arguments.of(from, to)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("everyPair")
    void only_the_listed_moves_are_allowed(PaymentStatus from, PaymentStatus to) {
        assertThat(from.canMoveTo(to)).isEqualTo(ALLOWED.contains(new Move(from, to)));
    }

    @ParameterizedTest
    @MethodSource("finalStates")
    void final_states_go_nowhere(PaymentStatus status) {
        assertThat(status.isFinal()).isTrue();
    }

    static Stream<PaymentStatus> finalStates() {
        return Stream.of(DECLINED, REFUNDED);
    }
}
