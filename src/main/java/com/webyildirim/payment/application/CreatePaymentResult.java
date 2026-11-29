package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.Payment;

/** @param replayed true when the payment already existed for this idempotency key and nothing new was created. */
public record CreatePaymentResult(Payment payment, boolean replayed) {}
