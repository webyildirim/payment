package com.webyildirim.payment.adapter.out.persistence;

import com.webyildirim.payment.application.port.PaymentRepository;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
class PostgresPaymentRepository implements PaymentRepository, PanacheRepositoryBase<PaymentEntity, UUID> {

    @Override
    public void save(Payment payment) {
        PaymentEntity entity = findByIdOptional(payment.id().value()).orElseGet(PaymentEntity::new);
        boolean isNew = entity.id == null;
        entity.id = payment.id().value();
        entity.amount = payment.amount().amount();
        entity.currency = payment.amount().currency().getCurrencyCode();
        entity.paymentMethodToken = payment.paymentMethodToken();
        entity.status = payment.status();
        entity.providerReference = payment.providerReference();
        entity.failureReason = payment.failureReason();
        entity.createdAt = payment.createdAt();
        entity.updatedAt = payment.updatedAt();
        if (isNew) {
            persist(entity);
        }
    }

    @Override
    public Optional<Payment> findById(PaymentId id) {
        return findByIdOptional(id.value()).map(PostgresPaymentRepository::toDomain);
    }

    static Payment toDomain(PaymentEntity e) {
        return Payment.restore(
                new PaymentId(e.id),
                new Money(e.amount, Currency.getInstance(e.currency)),
                e.paymentMethodToken,
                e.status,
                e.providerReference,
                e.failureReason,
                e.createdAt,
                e.updatedAt);
    }
}
