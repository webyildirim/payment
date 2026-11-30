package com.webyildirim.payment.adapter.in.rest;

import static com.webyildirim.payment.TestTokens.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

@QuarkusTest
class IdempotencyIT {

    private static final String BODY = """
            {"amount": "49.90", "currency": "EUR", "paymentMethodToken": "tok_visa"}
            """;

    @Inject
    EntityManager em;

    private static Response post(String key, String body) {
        return given().contentType(ContentType.JSON).header("Idempotency-Key", key).body(body)
                .when().post("/payments");
    }

    @Test
    void a_retry_with_the_same_key_returns_the_original_with_200() {
        String key = UUID.randomUUID().toString();
        String firstId = post(key, BODY).then().statusCode(201).extract().path("id");

        post(key, BODY).then().statusCode(200)
                .header("Idempotent-Replayed", "true")
                .body("id", equalTo(firstId));
    }

    @Test
    void the_same_key_with_another_body_is_a_422_problem() {
        String key = UUID.randomUUID().toString();
        post(key, BODY).then().statusCode(201);

        post(key, BODY.replace("49.90", "4990.00")).then().statusCode(422)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:problem:idempotency-key-reused"));
    }

    @Test
    void no_key_no_payment() {
        given().contentType(ContentType.JSON).body(BODY).when().post("/payments")
                .then().statusCode(400)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:problem:idempotency-key-invalid"));
    }

    /**
     * Ten requests with one key at the same moment, as a client with an aggressive retry policy would send.
     * Honest note: I reverted the race handling in PaymentService and this test stayed green, because the
     * window between lookup and insert is too small to hit over HTTP. The race itself is pinned down by
     * PaymentServiceTest.losing_the_race_for_a_key_returns_the_winner and by
     * PostgresPaymentRepositoryIT.a_concurrent_insert_with_the_same_key_waits_for_the_first_and_then_loses.
     * This one stays as an end to end smoke test of the same promise.
     */
    @Test
    void concurrent_requests_with_one_key_create_exactly_one_payment() throws Exception {
        String key = "concurrent-" + UUID.randomUUID();
        int clients = 10;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Response>> futures;
        try (ExecutorService pool = Executors.newFixedThreadPool(clients)) {
            futures = IntStream.range(0, clients)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        return post(key, BODY);
                    }))
                    .toList();
            start.countDown();
        }

        List<Integer> statuses = futures.stream().map(f -> join(f).statusCode()).toList();
        List<String> ids = futures.stream().map(f -> join(f).<String>path("id")).distinct().toList();

        assertThat(statuses).containsOnly(200, 201);
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(ids).hasSize(1);
        Number rows = (Number) em.createNativeQuery("SELECT count(*) FROM payment WHERE idempotency_key = :k")
                .setParameter("k", key).getSingleResult();
        assertThat(rows.intValue()).isEqualTo(1);
    }

    private static Response join(Future<Response> f) {
        try {
            return f.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
