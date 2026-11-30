package com.webyildirim.payment.adapter.in.rest;

import com.webyildirim.payment.application.CreatePaymentCommand;
import com.webyildirim.payment.application.PaymentService;
import com.webyildirim.payment.domain.Money;
import com.webyildirim.payment.domain.Payment;
import com.webyildirim.payment.domain.PaymentId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.UUID;

@Path("/payments")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PaymentResource {

    private final PaymentService service;

    public PaymentResource(PaymentService service) {
        this.service = service;
    }

    @POST
    public Response create(@Valid @NotNull CreatePaymentRequest request) {
        Money amount = Money.of(request.amount(), request.currency());
        Payment payment = service.create(new CreatePaymentCommand(amount, request.paymentMethodToken()));
        return Response.created(URI.create("/payments/" + payment.id()))
                .entity(PaymentResponse.from(payment))
                .build();
    }

    @GET
    @Path("/{id}")
    public PaymentResponse get(@PathParam("id") UUID id) {
        return PaymentResponse.from(service.get(new PaymentId(id)));
    }
}
