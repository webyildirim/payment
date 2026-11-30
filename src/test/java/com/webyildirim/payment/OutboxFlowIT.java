package com.webyildirim.payment;

import static com.webyildirim.payment.TestTokens.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import com.webyildirim.payment.application.OutboxRelay;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The whole path: HTTP in, outbox row, relay, sandbox provider, status out. The relay is run by hand. */
@QuarkusTest
class OutboxFlowIT {

    @Inject
    OutboxRelay relay;

    @Inject
    EntityManager em;

    private static String create(String token) {
        return given().contentType(ContentType.JSON).header("Idempotency-Key", UUID.randomUUID().toString())
                .body("{\"amount\": \"30.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"" + token + "\"}")
                .when().post("/payments")
                .then().statusCode(201).body("status", equalTo("PENDING"))
                .extract().path("id");
    }

    private void drainOutbox() {
        for (int i = 0; i < 50 && relay.runOnce() > 0; i++) {
            // keep going until nothing is due
        }
    }

    @Test
    void an_approved_card_ends_up_succeeded_with_a_provider_reference() {
        String id = create("tok_visa");
        drainOutbox();
        given().when().get("/payments/" + id).then().statusCode(200)
                .body("status", equalTo("SUCCEEDED"))
                .body("providerReference", containsString("sbx_ch_"));
    }

    @Test
    void a_declined_card_ends_up_declined_with_the_reason() {
        String id = create("tok_decline");
        drainOutbox();
        given().when().get("/payments/" + id).then()
                .body("status", equalTo("DECLINED"))
                .body("failureReason", equalTo("card_declined"));
    }

    @Test
    void a_provider_that_does_not_answer_leaves_the_payment_pending_with_a_retry_planned() {
        String id = create("tok_unavailable");
        drainOutbox();
        given().when().get("/payments/" + id).then().body("status", equalTo("PENDING"));

        Object[] row = (Object[]) em.createNativeQuery(
                        "SELECT status, attempts, next_attempt_at > now() FROM payment_outbox WHERE payment_id = :id")
                .setParameter("id", UUID.fromString(id)).getSingleResult();
        assertThat(row[0]).isEqualTo("PENDING");
        assertThat(((Number) row[1]).intValue()).isEqualTo(1);
        assertThat(row[2]).isEqualTo(true);
    }

    @Test
    void the_metrics_endpoint_shows_provider_calls() {
        create("tok_visa");
        drainOutbox();
        given().when().get("/q/metrics").then().statusCode(200)
                .body(containsString("payment_provider_calls_seconds_count"))
                .body(containsString("payment_outbox_backlog"));
    }
}
