package com.webyildirim.payment.adapter.in.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The body of POST /payments.
 *
 * @param amount a decimal string such as "25.00". A string, not a JSON number, so no client turns it into a float.
 * @param currency ISO 4217 code, for example EUR.
 * @param paymentMethodToken the token the provider's card form gave the client. Never a card number.
 * @param externalReference optional. The merchant's own reference, usually an order number, 1 to 100 printable
 *                          ASCII characters. Not unique: one order can have several attempts.
 */
public record CreatePaymentRequest(
        @NotBlank @Pattern(regexp = "-?\\d{1,15}(\\.\\d{1,4})?", message = "must be a decimal number such as 25.00")
        String amount,
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be a three letter ISO 4217 code")
        String currency,
        @NotBlank @Size(max = 200)
        String paymentMethodToken,
        @Pattern(regexp = "[!-~]{1,100}", message = "must be 1 to 100 printable ASCII characters")
        String externalReference) {}
