package com.webyildirim.payment;

import static com.webyildirim.payment.TestTokens.given;
import static org.hamcrest.Matchers.equalTo;

import com.webyildirim.payment.application.OutboxCleanup;
import com.webyildirim.payment.application.OutboxRelay;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * What the cleanup must leave alone, over the whole path: the payment, its outcome, and the idempotency key
 * (ADR-0009). In tests the retention is zero and the relay and the cleanup are run by hand.
 */
@QuarkusTest
class OutboxCleanupIT {

    @Inject
    OutboxRelay relay;

    @Inject
    OutboxCleanup cleanup;

    @Inject
    EntityManager em;

    private static final String BODY = "{\"amount\": \"30.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"%s\"}";

    private static String create(String key, String token) {
        return given().contentType(ContentType.JSON).header("Idempotency-Key", key).body(BODY.formatted(token))
                .when().post("/payments")
                .then().statusCode(201).extract().path("id");
    }

    private void drainOutbox() {
        for (int i = 0; i < 50 && relay.runOnce() > 0; i++) {
            // keep going until nothing is due
        }
    }

    private int outboxRows(String paymentId) {
        return QuarkusTransaction.requiringNew().call(() -> ((Number) em.createNativeQuery(
                        "SELECT count(*) FROM payment_outbox WHERE payment_id = :id")
                .setParameter("id", UUID.fromString(paymentId)).getSingleResult()).intValue());
    }

    @Test
    void a_cleaned_up_payment_keeps_its_outcome_and_its_idempotency_key() {
        String key = UUID.randomUUID().toString();
        String id = create(key, "tok_visa");
        drainOutbox();
        given().when().get("/payments/" + id).then().statusCode(200).body("status", equalTo("SUCCEEDED"));
        org.assertj.core.api.Assertions.assertThat(outboxRows(id)).isEqualTo(1);

        int deleted = cleanup.runOnce();

        org.assertj.core.api.Assertions.assertThat(deleted).isGreaterThanOrEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(outboxRows(id)).as("the finished task is gone").isZero();
        given().when().get("/payments/" + id).then().statusCode(200).body("status", equalTo("SUCCEEDED"));
        // A client that retries with the same key after the cleanup gets the original payment, not a second charge.
        given().contentType(ContentType.JSON).header("Idempotency-Key", key).body(BODY.formatted("tok_visa"))
                .when().post("/payments")
                .then().statusCode(200).header("Idempotent-Replayed", "true").body("id", equalTo(id));
    }

    @Test
    void a_task_that_is_still_waiting_for_the_provider_survives_the_cleanup() {
        String id = create(UUID.randomUUID().toString(), "tok_unavailable");
        drainOutbox();

        cleanup.runOnce();

        org.assertj.core.api.Assertions.assertThat(outboxRows(id)).as("still retrying").isEqualTo(1);
        given().when().get("/payments/" + id).then().statusCode(200).body("status", equalTo("PENDING"));
    }
}
