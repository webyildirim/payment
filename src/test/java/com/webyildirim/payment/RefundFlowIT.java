package com.webyildirim.payment;

import static com.webyildirim.payment.TestTokens.given;
import static org.hamcrest.Matchers.equalTo;

import com.webyildirim.payment.application.OutboxRelay;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class RefundFlowIT {

    @Inject
    OutboxRelay relay;

    private static String create(String token) {
        return given().contentType(ContentType.JSON).header("Idempotency-Key", UUID.randomUUID().toString())
                .body("{\"amount\": \"12.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"" + token + "\"}")
                .when().post("/payments")
                .then().statusCode(201).extract().path("id");
    }

    private void drainOutbox() {
        for (int i = 0; i < 50 && relay.runOnce() > 0; i++) {
            // keep going until nothing is due
        }
    }

    @Test
    void a_succeeded_payment_can_be_refunded_and_asking_twice_is_harmless() {
        String id = create("tok_visa");
        drainOutbox();

        given().when().post("/payments/" + id + "/refund").then().statusCode(202).body("status", equalTo("REFUND_PENDING"));
        given().when().post("/payments/" + id + "/refund").then().statusCode(200).body("status", equalTo("REFUND_PENDING"));
        drainOutbox();

        given().when().get("/payments/" + id).then().body("status", equalTo("REFUNDED"));
        given().when().post("/payments/" + id + "/refund").then().statusCode(200).body("status", equalTo("REFUNDED"));
    }

    @Test
    void a_refund_the_provider_rejects_leaves_the_payment_succeeded_with_the_reason() {
        String id = create("tok_refund_reject");
        drainOutbox();

        given().when().post("/payments/" + id + "/refund").then().statusCode(202);
        drainOutbox();

        given().when().get("/payments/" + id).then()
                .body("status", equalTo("SUCCEEDED"))
                .body("failureReason", equalTo("refund_not_allowed"));
    }

    @Test
    void a_pending_payment_cannot_be_refunded() {
        String id = create("tok_unavailable");

        given().when().post("/payments/" + id + "/refund").then().statusCode(409)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:problem:illegal-transition"));
    }

    @Test
    void a_declined_payment_cannot_be_refunded() {
        String id = create("tok_decline");
        drainOutbox();

        given().when().post("/payments/" + id + "/refund").then().statusCode(409);
    }

    @Test
    void refunding_an_unknown_payment_is_a_404() {
        given().when().post("/payments/" + UUID.randomUUID() + "/refund").then().statusCode(404);
    }
}
