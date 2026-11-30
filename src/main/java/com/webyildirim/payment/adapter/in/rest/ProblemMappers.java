package com.webyildirim.payment.adapter.in.rest;

import com.webyildirim.payment.application.IdempotencyKeyReusedException;
import com.webyildirim.payment.application.InvalidSearchException;
import com.webyildirim.payment.application.InvalidIdempotencyKeyException;
import com.webyildirim.payment.application.PaymentNotFoundException;
import com.webyildirim.payment.domain.IllegalTransitionException;
import com.webyildirim.payment.domain.InvalidPaymentException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import java.util.Comparator;
import java.util.List;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/**
 * Turns exceptions into problem responses. The rule: a client sees a message only when we wrote that
 * message for a client. Anything unexpected becomes a plain 500 and the details go to the log.
 */
class ProblemMappers {

    private static final Logger LOG = Logger.getLogger(ProblemMappers.class);

    /** Jakarta REST has no constant for 422. */
    private static final int UNPROCESSABLE_CONTENT = 422;

    @ServerExceptionMapper
    Response notFound(PaymentNotFoundException e) {
        return Problem.of("payment-not-found", "Payment not found", 404, e.getMessage()).toResponse();
    }

    @ServerExceptionMapper
    Response invalidPayment(InvalidPaymentException e) {
        return Problem.of("invalid-payment", "The payment is not valid", UNPROCESSABLE_CONTENT, e.getMessage())
                .toResponse();
    }

    @ServerExceptionMapper
    Response invalidIdempotencyKey(InvalidIdempotencyKeyException e) {
        return Problem.of("idempotency-key-invalid", "Idempotency-Key missing or malformed", 400, e.getMessage())
                .toResponse();
    }

    @ServerExceptionMapper
    Response idempotencyKeyReused(IdempotencyKeyReusedException e) {
        return Problem.of("idempotency-key-reused", "Idempotency-Key reused with a different request",
                UNPROCESSABLE_CONTENT, e.getMessage()).toResponse();
    }

    @ServerExceptionMapper
    Response illegalTransition(IllegalTransitionException e) {
        return Problem.of("illegal-transition", "Not allowed in the current state", 409, e.getMessage())
                .toResponse();
    }

    @ServerExceptionMapper
    Response validation(ConstraintViolationException e) {
        List<Problem.FieldError> errors = e.getConstraintViolations().stream()
                .map(v -> new Problem.FieldError(fieldName(v), v.getMessage()))
                .sorted(Comparator.comparing(Problem.FieldError::field))
                .toList();
        return new Problem("urn:problem:validation", "The request is not valid", 400,
                "One or more fields are missing or malformed", errors).toResponse();
    }

    @ServerExceptionMapper
    Response invalidSearch(InvalidSearchException e) {
        return new Problem("urn:problem:validation", "The request is not valid", 400,
                "One or more fields are missing or malformed", List.of(new Problem.FieldError(e.field(), e.getMessage())))
                .toResponse();
    }

    @ServerExceptionMapper
    Response webApplication(WebApplicationException e) {
        int status = e.getResponse().getStatus();
        Status known = Status.fromStatusCode(status);
        String title = known != null ? known.getReasonPhrase() : "HTTP " + status;
        return new Problem("about:blank", title, status, null, null).toResponse();
    }

    @ServerExceptionMapper
    Response unexpected(Exception e) {
        LOG.error("Unhandled exception", e);
        return Problem.of("internal", "Something went wrong on our side", 500, null)
                .toResponse();
    }

    /** "create.request.amount" becomes "amount". */
    private static String fieldName(ConstraintViolation<?> v) {
        String path = v.getPropertyPath().toString();
        return path.substring(path.lastIndexOf('.') + 1);
    }
}
