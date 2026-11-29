package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.OutboxRepository;
import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.application.port.PaymentRepository.KeyedPayment;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import com.webyildirim.payment.domain.PaymentStatus;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Clock;

/** The use cases a client can call. Each public method is one transaction. */
@ApplicationScoped
public class PaymentService {

    private final PaymentRepository payments;
    private final OutboxRepository outbox;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, OutboxRepository outbox, Clock clock) {
        this.payments = payments;
        this.outbox = outbox;
        this.clock = clock;
    }

    /**
     * Creates a payment, or returns the one already created with this key.
     * See ADR-0005 for why the key is stored on the payment row itself.
     *
     * <p>The provider is not called here. The charge goes into the outbox in this same transaction,
     * and the relay makes the call (ADR-0006). The client gets PENDING back and polls, or reads it later.
     */
    @Transactional
    public CreatePaymentResult create(IdempotencyKey key, CreatePaymentCommand command) {
        String fingerprint = command.fingerprint();

        var existing = payments.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            return replay(key, existing.get(), fingerprint);
        }

        Payment payment = Payment.create(PaymentId.newId(), command.amount(), command.paymentMethodToken(), clock.instant());
        if (payments.addIfKeyIsNew(payment, key, fingerprint)) {
            outbox.enqueue(payment.id(), Operation.CHARGE, payment.createdAt());
            return new CreatePaymentResult(payment, false);
        }
        // Another request with the same key committed between our lookup and our insert.
        KeyedPayment winner = payments.findByIdempotencyKey(key)
                .orElseThrow(() -> new IllegalStateException("Key " + key.value() + " was taken but cannot be read"));
        return replay(key, winner, fingerprint);
    }

    /**
     * Asks for a full refund of a succeeded payment. Like a charge, the provider call goes through the outbox.
     * Asking again while the refund is under way, or after it is done, changes nothing and returns the
     * payment as it is, so a client can retry safely without a key.
     *
     * @throws com.webyildirim.payment.domain.IllegalTransitionException if the payment was never charged
     */
    @Transactional
    public RefundResult requestRefund(PaymentId id) {
        Payment payment = payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
        if (payment.status() == PaymentStatus.REFUND_PENDING || payment.status() == PaymentStatus.REFUNDED) {
            return new RefundResult(payment, false);
        }
        payment.requestRefund(clock.instant());
        payments.update(payment);
        outbox.enqueue(payment.id(), Operation.REFUND, payment.updatedAt());
        return new RefundResult(payment, true);
    }

    /** @param requested false when a refund was already under way or done and nothing new was queued. */
    public record RefundResult(Payment payment, boolean requested) {}

    @Transactional
    public Payment get(PaymentId id) {
        return payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
    }

    private static CreatePaymentResult replay(IdempotencyKey key, KeyedPayment existing, String fingerprint) {
        if (!existing.requestFingerprint().equals(fingerprint)) {
            throw new IdempotencyKeyReusedException(key);
        }
        return new CreatePaymentResult(existing.payment(), true);
    }
}
