package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.Payment;
import java.time.Instant;

/**
 * What to look for when listing payments. Every part is optional but at least one must be given:
 * a list of all payments, page after page, is not something this service offers.
 *
 * @param externalReference the merchant's own reference, matched exactly
 * @param createdFrom the earliest creation time, inclusive
 * @param createdTo the latest creation time, exclusive. Exclusive so that two consecutive ranges
 *                  (midnight to midnight) never count a payment twice.
 */
public record PaymentFilter(String externalReference, Instant createdFrom, Instant createdTo) {

    public PaymentFilter {
        if (externalReference != null && !Payment.isValidExternalReference(externalReference)) {
            throw new InvalidSearchException("externalReference",
                    "must be 1 to " + Payment.MAX_EXTERNAL_REFERENCE_LENGTH + " printable ASCII characters");
        }
        if (externalReference == null && createdFrom == null && createdTo == null) {
            throw new InvalidSearchException("filter", "give at least one of externalReference, createdFrom or createdTo");
        }
        if (createdFrom != null && createdTo != null && !createdFrom.isBefore(createdTo)) {
            throw new InvalidSearchException("createdTo", "must be after createdFrom");
        }
    }

    public static PaymentFilter byReference(String externalReference) {
        return new PaymentFilter(externalReference, null, null);
    }
}
