package com.webyildirim.payment.adapter.out.persistence;

import com.webyildirim.payment.domain.PaymentStatus;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The row. Kept apart from the domain Payment so that the table can change without the model noticing. */
@Entity
@Table(name = "payment")
public class PaymentEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(nullable = false, precision = 19, scale = 4)
    public BigDecimal amount;

    @Column(nullable = false, length = 3)
    public String currency;

    @Column(name = "payment_method_token", nullable = false, length = 200)
    public String paymentMethodToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    public PaymentStatus status;

    @Column(name = "external_reference", length = 100)
    public String externalReference;

    @Column(name = "provider_reference", length = 100)
    public String providerReference;

    @Column(name = "failure_reason", length = 200)
    public String failureReason;

    @Column(name = "idempotency_key", length = 100)
    public String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64)
    public String requestFingerprint;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    /** Two writers updating the same payment at once: the second one fails instead of silently winning. */
    @Version
    @Column(nullable = false)
    public long version;
}
