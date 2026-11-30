package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Clock;

/** The use cases a client can call. Each public method is one transaction. */
@ApplicationScoped
public class PaymentService {

    private final PaymentRepository payments;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, Clock clock) {
        this.payments = payments;
        this.clock = clock;
    }

    @Transactional
    public Payment create(CreatePaymentCommand command) {
        Payment payment = Payment.create(PaymentId.newId(), command.amount(), command.paymentMethodToken(), clock.instant());
        payments.save(payment);
        return payment;
    }

    @Transactional
    public Payment get(PaymentId id) {
        return payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
    }
}
