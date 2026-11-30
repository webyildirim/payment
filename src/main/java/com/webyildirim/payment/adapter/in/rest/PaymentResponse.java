package com.webyildirim.payment.adapter.in.rest;

import com.webyildirim.payment.domain.Payment;
import java.time.Instant;

public record PaymentResponse(
        String id,
        String amount,
        String currency,
        String externalReference,
        String amountInDefault,
        String defaultCurrency,
        String fxRate,
        String fxRateDate,
        String status,
        String providerReference,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {

    static PaymentResponse from(Payment p) {
        return new PaymentResponse(
                p.id().toString(),
                p.amount().amount().toPlainString(),
                p.amount().currency().getCurrencyCode(),
                p.externalReference(),
                p.conversion() == null ? null : p.conversion().amountInDefault().amount().toPlainString(),
                p.conversion() == null ? null : p.conversion().amountInDefault().currency().getCurrencyCode(),
                p.conversion() == null ? null : p.conversion().rate().toPlainString(),
                p.conversion() == null ? null : p.conversion().rateDate().toString(),
                p.status().name(),
                p.providerReference(),
                p.failureReason(),
                p.createdAt(),
                p.updatedAt());
    }
}
