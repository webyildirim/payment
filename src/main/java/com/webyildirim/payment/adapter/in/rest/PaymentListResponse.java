package com.webyildirim.payment.adapter.in.rest;

import com.webyildirim.payment.application.PaymentPage;
import java.util.List;

/**
 * One page of payments, newest first.
 *
 * @param page zero based
 * @param hasNext whether a following page exists. There is no total: counting every match on each request
 *                costs more than a client that pages until {@code hasNext} is false needs.
 */
public record PaymentListResponse(List<PaymentResponse> items, int page, int size, boolean hasNext) {

    static PaymentListResponse from(PaymentPage page) {
        return new PaymentListResponse(page.items().stream().map(PaymentResponse::from).toList(),
                page.page(), page.size(), page.hasNext());
    }
}
