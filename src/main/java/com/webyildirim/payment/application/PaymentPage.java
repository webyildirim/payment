package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.Payment;
import java.util.List;

/**
 * One page of payments.
 *
 * @param page zero based
 * @param hasNext whether a following page exists
 */
public record PaymentPage(List<Payment> items, int page, int size, boolean hasNext) {}
