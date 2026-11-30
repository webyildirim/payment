package com.webyildirim.payment.application;

import com.webyildirim.payment.domain.Money;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record CreatePaymentCommand(Money amount, String paymentMethodToken, String externalReference) {

    /** A hash of everything that makes this request what it is. Two requests with one key must match on it. */
    String fingerprint() {
        String canonical = amount.amount().toPlainString() + "|" + amount.currency().getCurrencyCode() + "|" + paymentMethodToken;
        if (externalReference != null) {
            // Appended only when present, so a request without a reference keeps the fingerprint it always had.
            canonical += "|ref:" + externalReference;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every JVM ships SHA-256", e);
        }
    }
}
