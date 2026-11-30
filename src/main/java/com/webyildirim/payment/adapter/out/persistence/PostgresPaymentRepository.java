package com.webyildirim.payment.adapter.out.persistence;

import com.webyildirim.payment.application.IdempotencyKey;
import com.webyildirim.payment.application.PaymentFilter;
import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Conversion;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
class PostgresPaymentRepository implements PaymentRepository, PanacheRepositoryBase<PaymentEntity, UUID> {

    /**
     * ON CONFLICT DO NOTHING instead of insert-and-catch: a failed insert would poison the whole
     * transaction, while this one simply reports zero rows and lets the caller read the winner.
     * If a concurrent transaction holds the same key uncommitted, Postgres waits for it to finish.
     */
    @Override
    public boolean addIfKeyIsNew(Payment payment, IdempotencyKey key, String requestFingerprint) {
        int inserted = getEntityManager().createNativeQuery("""
                        INSERT INTO payment (id, amount, currency, payment_method_token, external_reference, default_currency, amount_in_default,
                                             fx_rate, fx_rate_date, status, provider_reference,
                                             failure_reason, idempotency_key, request_fingerprint, created_at, updated_at, version)
                        VALUES (:id, :amount, :currency, :token, :externalReference, :defaultCurrency, :amountInDefault,
                                :fxRate, :fxRateDate, :status, :providerReference,
                                :failureReason, :key, :fingerprint, :createdAt, :updatedAt, 0)
                        ON CONFLICT (idempotency_key) DO NOTHING
                        """)
                .setParameter("id", payment.id().value())
                .setParameter("amount", payment.amount().amount())
                .setParameter("currency", payment.amount().currency().getCurrencyCode())
                .setParameter("token", payment.paymentMethodToken())
                .setParameter("externalReference", payment.externalReference())
                .setParameter("defaultCurrency", payment.conversion() == null ? null : payment.conversion().amountInDefault().currency().getCurrencyCode())
                .setParameter("amountInDefault", payment.conversion() == null ? null : payment.conversion().amountInDefault().amount())
                .setParameter("fxRate", payment.conversion() == null ? null : payment.conversion().rate())
                .setParameter("fxRateDate", payment.conversion() == null ? null : payment.conversion().rateDate())
                .setParameter("status", payment.status().name())
                .setParameter("providerReference", payment.providerReference())
                .setParameter("failureReason", payment.failureReason())
                .setParameter("key", key.value())
                .setParameter("fingerprint", requestFingerprint)
                .setParameter("createdAt", payment.createdAt())
                .setParameter("updatedAt", payment.updatedAt())
                .executeUpdate();
        return inserted == 1;
    }

    @Override
    public void update(Payment payment) {
        PaymentEntity entity = findByIdOptional(payment.id().value())
                .orElseThrow(() -> new IllegalStateException("Payment " + payment.id() + " was never stored"));
        entity.status = payment.status();
        entity.providerReference = payment.providerReference();
        entity.failureReason = payment.failureReason();
        entity.updatedAt = payment.updatedAt();
    }

    @Override
    public Optional<Payment> findById(PaymentId id) {
        return findByIdOptional(id.value()).map(PostgresPaymentRepository::toDomain);
    }

    @Override
    public Optional<KeyedPayment> findByIdempotencyKey(IdempotencyKey key) {
        return find("idempotencyKey", key.value()).firstResultOptional()
                .map(e -> new KeyedPayment(toDomain(e), e.requestFingerprint));
    }

    @Override
    public List<Payment> search(PaymentFilter filter, int offset, int limit) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.externalReference() != null) {
            conditions.add("externalReference = :reference");
            params.put("reference", filter.externalReference());
        }
        if (filter.createdFrom() != null) {
            conditions.add("createdAt >= :from");
            params.put("from", filter.createdFrom());
        }
        if (filter.createdTo() != null) {
            conditions.add("createdAt < :to");
            params.put("to", filter.createdTo());
        }
        String where = String.join(" and ", conditions);
        return find(where + " order by createdAt desc, id desc", params)
                .range(offset, offset + limit - 1)
                .list().stream().map(PostgresPaymentRepository::toDomain).toList();
    }

    private static Conversion conversion(PaymentEntity e) {
        if (e.defaultCurrency == null) {
            return null;
        }
        return new Conversion(new Money(e.amountInDefault, Currency.getInstance(e.defaultCurrency)), e.fxRate, e.fxRateDate);
    }

    static Payment toDomain(PaymentEntity e) {
        return Payment.restore(
                new PaymentId(e.id),
                new Money(e.amount, Currency.getInstance(e.currency)),
                e.paymentMethodToken,
                e.externalReference,
                conversion(e),
                e.status,
                e.providerReference,
                e.failureReason,
                e.createdAt,
                e.updatedAt);
    }
}
