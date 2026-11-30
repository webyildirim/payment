package com.webyildirim.payment;

import static com.webyildirim.payment.TestTokens.CREATE;
import static com.webyildirim.payment.TestTokens.READ;
import static com.webyildirim.payment.TestTokens.REFUND;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Who may do what (ADR-0011). 401 means the service does not know who is asking, 403 means it knows and the
 * answer is no. Every endpoint is checked with no token, with a token that is bad in one specific way, and with
 * tokens that carry the wrong permission.
 */
@QuarkusTest
class SecurityIT {

    private static final String BODY = "{\"amount\": \"10.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"tok_visa\"}";
    private static final String ANY_ID = "7d3f1d0e-2f7a-4d55-9a57-3c1c7f0e0d11";

    /** One call per endpoint, as a function of the token (null means no Authorization header at all). */
    private static ValidatableResponse create(String token) {
        return request(token).contentType(ContentType.JSON).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(BODY).when().post("/payments").then();
    }

    private static ValidatableResponse get(String token) {
        return request(token).when().get("/payments/" + ANY_ID).then();
    }

    private static ValidatableResponse list(String token) {
        return request(token).queryParam("externalReference", "ORD-1").when().get("/payments").then();
    }

    private static ValidatableResponse refund(String token) {
        return request(token).when().post("/payments/" + ANY_ID + "/refund").then();
    }

    private static io.restassured.specification.RequestSpecification request(String token) {
        return token == null ? given() : TestTokens.withToken(token);
    }

    private static final java.util.Map<String, Function<String, ValidatableResponse>> ENDPOINTS = java.util.Map.of(
            "POST /payments", SecurityIT::create,
            "GET /payments/{id}", SecurityIT::get,
            "GET /payments?externalReference", SecurityIT::list,
            "POST /payments/{id}/refund", SecurityIT::refund);

    @Test
    void without_a_token_every_endpoint_is_a_401() {
        ENDPOINTS.forEach((name, call) -> call.apply(null).statusCode(401));
    }

    @Test
    void a_token_that_is_bad_in_any_way_is_a_401_not_a_403() {
        for (String bad : new String[] {
                TestTokens.expired(READ, CREATE, REFUND),
                TestTokens.fromAnotherIssuer(READ, CREATE, REFUND),
                TestTokens.forAnotherAudience(READ, CREATE, REFUND),
                TestTokens.signedByAnotherKey(READ, CREATE, REFUND),
                "not.a.token",
                "garbage"}) {
            ENDPOINTS.forEach((name, call) -> call.apply(bad).statusCode(401));
        }
    }

    @Test
    void a_valid_token_without_any_permission_is_a_403_everywhere() {
        String nobody = TestTokens.valid();
        ENDPOINTS.forEach((name, call) -> call.apply(nobody).statusCode(403));
    }

    @Test
    void the_read_permission_reads_and_nothing_else() {
        String reader = TestTokens.valid(READ);

        get(reader).statusCode(404);   // allowed: the payment just does not exist
        list(reader).statusCode(200);
        create(reader).statusCode(403);
        refund(reader).statusCode(403);
    }

    @Test
    void the_write_permission_creates_and_nothing_else() {
        String writer = TestTokens.valid(CREATE);

        create(writer).statusCode(201);
        get(writer).statusCode(403);
        list(writer).statusCode(403);
        refund(writer).statusCode(403);
    }

    @Test
    void the_refund_permission_refunds_and_nothing_else() {
        // A payment to refund, made and settled by a client that may do everything.
        String id = TestTokens.given().contentType(ContentType.JSON).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(BODY).when().post("/payments").then().statusCode(201).extract().path("id");
        String refunder = TestTokens.valid(REFUND);

        create(refunder).statusCode(403);
        get(refunder).statusCode(403);
        list(refunder).statusCode(403);
        // Allowed to try: the payment is still PENDING, so the answer is the state machine's 409, not a 403.
        TestTokens.withToken(refunder).when().post("/payments/" + id + "/refund").then()
                .statusCode(409).body("type", equalTo("urn:problem:illegal-transition"));
    }

    @Test
    void the_health_checks_and_metrics_need_no_token_but_the_rest_of_the_platform_endpoints_do() {
        given().when().get("/q/health/ready").then().statusCode(200);
        given().when().get("/q/health/live").then().statusCode(200);
        given().when().get("/q/metrics").then().statusCode(200);
        given().when().get("/q/openapi").then().statusCode(401);
        // A valid token with no permission is enough for what has no permission of its own.
        TestTokens.withToken(TestTokens.valid()).when().get("/q/openapi").then().statusCode(200);
    }
}
