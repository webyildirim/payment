package com.webyildirim.payment.application;

import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A fake of the port for fast unit tests. The real one is tested against Postgres in PostgresPaymentRepositoryIT. */
public class InMemoryPaymentRepository implements PaymentRepository {

    private final Map<PaymentId, Payment> byId = new HashMap<>();
    private final Map<IdempotencyKey, KeyedPayment> byKey = new HashMap<>();
    public int inserts;

    @Override
    public synchronized boolean addIfKeyIsNew(Payment payment, IdempotencyKey key, String requestFingerprint) {
        if (byKey.containsKey(key)) {
            return false;
        }
        byId.put(payment.id(), payment);
        byKey.put(key, new KeyedPayment(payment, requestFingerprint));
        inserts++;
        return true;
    }

    @Override
    public synchronized void update(Payment payment) {
        if (!byId.containsKey(payment.id())) {
            throw new IllegalStateException("Payment " + payment.id() + " was never stored");
        }
        byId.put(payment.id(), payment);
    }

    @Override
    public synchronized Optional<Payment> findById(PaymentId id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public synchronized Optional<KeyedPayment> findByIdempotencyKey(IdempotencyKey key) {
        return Optional.ofNullable(byKey.get(key));
    }

    @Override
    public synchronized List<Payment> search(PaymentFilter filter, int offset, int limit) {
        // Same rules as the real query: every part that is set must match, from inclusive, to exclusive,
        // newest first, ties by id, so that paging is stable.
        return byId.values().stream()
                .filter(p -> filter.externalReference() == null || filter.externalReference().equals(p.externalReference()))
                .filter(p -> filter.createdFrom() == null || !p.createdAt().isBefore(filter.createdFrom()))
                .filter(p -> filter.createdTo() == null || p.createdAt().isBefore(filter.createdTo()))
                .sorted(Comparator.comparing(Payment::createdAt).thenComparing(p -> p.id().value()).reversed())
                .skip(offset).limit(limit).toList();
    }

    public synchronized int size() {
        return byId.size();
    }
}
