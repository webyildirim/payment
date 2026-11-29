package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.Money;

public record CreatePaymentCommand(Money amount, String paymentMethodToken) {}
