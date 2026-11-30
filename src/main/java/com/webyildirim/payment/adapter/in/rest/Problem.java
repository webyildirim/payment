package com.webyildirim.payment.adapter.in.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.ws.rs.core.Response;
import java.util.List;

/**
 * An error body in the problem details format (RFC 9457, which replaced RFC 7807).
 * Every error this service returns has this shape, so a client needs one error handler, not five.
 *
 * @param type a stable identifier a client can switch on. The title and detail are for humans and may change.
 * @param errors field level messages for a request that failed validation, otherwise absent.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Problem(String type, String title, int status, String detail, List<FieldError> errors) {

    public static final String MEDIA_TYPE = "application/problem+json";

    public record FieldError(String field, String message) {}

    static Problem of(String code, String title, int status, String detail) {
        return new Problem("urn:problem:" + code, title, status, detail, null);
    }

    Response toResponse() {
        return Response.status(status).type(MEDIA_TYPE).entity(this).build();
    }
}
