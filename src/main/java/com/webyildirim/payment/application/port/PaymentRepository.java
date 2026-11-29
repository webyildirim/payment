package com.webyildirim.payment.application.port;

import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import java.util.Optional;

/** Where payments are kept. The application does not care that it is Postgres. */
public interface PaymentRepository {

    /** Inserts a new payment or updates an existing one. Must run inside a transaction. */
    void save(Payment payment);

    Optional<Payment> findById(PaymentId id);
}
