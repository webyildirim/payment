package com.webyildirim.payment.application.port;

import com.webyildirim.payment.application.IdempotencyKey;
import com.webyildirim.payment.application.PaymentFilter;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import java.util.List;
import java.util.Optional;

/** Where payments are kept. The application does not care that it is Postgres. All methods need a transaction. */
public interface PaymentRepository {

    /**
     * Stores a new payment unless one with the same idempotency key is already there.
     * Must be safe when two transactions try the same key at the same moment: exactly one wins.
     *
     * @return true if this payment was stored, false if the key was taken
     */
    boolean addIfKeyIsNew(Payment payment, IdempotencyKey key, String requestFingerprint);

    /** Writes the current state of an existing payment. */
    void update(Payment payment);

    Optional<Payment> findById(PaymentId id);

    Optional<KeyedPayment> findByIdempotencyKey(IdempotencyKey key);

    /**
     * The payments that match every part of the filter that is set, newest first (ties broken by id so that
     * paging is stable).
     *
     * @param offset how many rows to skip
     * @param limit the most rows to return
     */
    List<Payment> search(PaymentFilter filter, int offset, int limit);

    record KeyedPayment(Payment payment, String requestFingerprint) {}
}
