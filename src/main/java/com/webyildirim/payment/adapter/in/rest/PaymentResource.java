package com.webyildirim.payment.adapter.in.rest;

import com.webyildirim.payment.application.CreatePaymentCommand;
import com.webyildirim.payment.application.CreatePaymentResult;
import com.webyildirim.payment.application.IdempotencyKey;
import com.webyildirim.payment.application.InvalidIdempotencyKeyException;
import com.webyildirim.payment.application.InvalidSearchException;
import com.webyildirim.payment.application.PaymentFilter;
import com.webyildirim.payment.application.PaymentService;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import jakarta.validation.Valid;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.DefaultValue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@Path("/payments")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PaymentResource {

    private final PaymentService service;

    public PaymentResource(PaymentService service) {
        this.service = service;
    }

    /**
     * Creates a payment. The Idempotency-Key header is required: a retry with the same key and the same
     * body returns the original payment with 200 instead of creating a second one.
     */
    @POST
    public Response create(@HeaderParam("Idempotency-Key") String idempotencyKey,
                           @Valid @NotNull CreatePaymentRequest request) {
        if (idempotencyKey == null) {
            throw new InvalidIdempotencyKeyException("The Idempotency-Key header is required on POST /payments");
        }
        IdempotencyKey key = new IdempotencyKey(idempotencyKey);
        Money amount = Money.of(request.amount(), request.currency());

        CreatePaymentResult result = service.create(key, new CreatePaymentCommand(amount, request.paymentMethodToken(), request.externalReference()));

        Payment payment = result.payment();
        Response.ResponseBuilder response = result.replayed()
                ? Response.ok().header("Idempotent-Replayed", "true")
                : Response.created(URI.create("/payments/" + payment.id()));
        return response.entity(PaymentResponse.from(payment)).build();
    }

    /**
     * Asks for a full refund. 202 when a refund was queued, 200 when one was already under way or done.
     * 409 if the payment has not succeeded.
     */
    @POST
    @Path("/{id}/refund")
    @Consumes(MediaType.WILDCARD)
    public Response refund(@PathParam("id") UUID id) {
        PaymentService.RefundResult result = service.requestRefund(new PaymentId(id));
        Response.ResponseBuilder response = result.requested() ? Response.accepted() : Response.ok();
        return response.entity(PaymentResponse.from(result.payment())).build();
    }

    /**
     * The payments that match the filter, newest first. At least one of {@code externalReference},
     * {@code createdFrom} (inclusive) and {@code createdTo} (exclusive) is required; the times are ISO-8601
     * instants such as {@code 2026-11-30T00:00:00Z}. Paging is by {@code page} (zero based) and {@code size} (1 to 100).
     */
    @GET
    public PaymentListResponse list(
            @QueryParam("externalReference") String externalReference,
            @QueryParam("createdFrom") String createdFrom,
            @QueryParam("createdTo") String createdTo,
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("50") @Min(1) @Max(100) int size) {
        PaymentFilter filter = new PaymentFilter(externalReference, instant("createdFrom", createdFrom), instant("createdTo", createdTo));
        return PaymentListResponse.from(service.search(filter, page, size));
    }

    /** Parsed by hand: a query parameter that fails to convert would be a 404, and this is the client's mistake. */
    private static Instant instant(String field, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidSearchException(field, "must be an ISO-8601 instant such as 2026-11-30T00:00:00Z");
        }
    }

    @GET
    @Path("/{id}")
    public PaymentResponse get(@PathParam("id") UUID id) {
        return PaymentResponse.from(service.get(new PaymentId(id)));
    }
}
