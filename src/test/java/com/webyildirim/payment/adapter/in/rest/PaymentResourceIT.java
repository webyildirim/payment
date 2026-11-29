package com.webyildirim.payment.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PaymentResourceIT {

    private static final String PROBLEM = "application/problem+json";

    @Test
    void create_returns_201_with_a_location_and_the_payment() {
        var response = given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("""
                        {"amount": "25.5", "currency": "EUR", "paymentMethodToken": "tok_visa"}
                        """)
                .when().post("/payments")
                .then().statusCode(201)
                .body("amount", equalTo("25.50"))
                .body("currency", equalTo("EUR"))
                .body("status", equalTo("PENDING"))
                .body("id", notNullValue())
                .extract();
        String id = response.path("id");
        org.assertj.core.api.Assertions.assertThat(response.header("Location")).endsWith("/payments/" + id);

        given().when().get("/payments/" + id)
                .then().statusCode(200)
                .body("id", equalTo(id))
                .body("status", equalTo("PENDING"));
    }

    @Test
    void an_unknown_payment_is_a_404_problem() {
        given().when().get("/payments/7d3f1d0e-2f7a-4d55-9a57-3c1c7f0e0d11")
                .then().statusCode(404)
                .contentType(PROBLEM)
                .body("type", equalTo("urn:problem:payment-not-found"))
                .body("status", equalTo(404));
    }

    @Test
    void an_id_that_is_not_a_uuid_is_a_404_problem_not_a_500() {
        given().when().get("/payments/not-a-uuid")
                .then().statusCode(404)
                .contentType(PROBLEM);
    }

    @Test
    void missing_fields_are_listed_one_by_one() {
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString()).body("{\"amount\": \"10\"}")
                .when().post("/payments")
                .then().statusCode(400)
                .contentType(PROBLEM)
                .body("type", equalTo("urn:problem:validation"))
                .body("errors.field", hasItems("currency", "paymentMethodToken"));
    }

    @Test
    void too_many_decimals_for_the_currency_is_a_422() {
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("""
                        {"amount": "10.5", "currency": "JPY", "paymentMethodToken": "tok"}
                        """)
                .when().post("/payments")
                .then().statusCode(422)
                .contentType(PROBLEM)
                .body("type", equalTo("urn:problem:invalid-payment"));
    }

    @Test
    void an_unknown_currency_is_a_422_not_a_500() {
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("""
                        {"amount": "10", "currency": "ZZZ", "paymentMethodToken": "tok"}
                        """)
                .when().post("/payments")
                .then().statusCode(422)
                .body("detail", equalTo("Unknown currency ZZZ"));
    }

    @Test
    void a_negative_amount_is_a_422() {
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("""
                        {"amount": "-3", "currency": "EUR", "paymentMethodToken": "tok"}
                        """)
                .when().post("/payments")
                .then().statusCode(422);
    }

    @Test
    void broken_json_is_a_400_problem_without_parser_details() {
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString()).body("{\"amount\": ")
                .when().post("/payments")
                .then().statusCode(400)
                .contentType(PROBLEM)
                .body("detail", nullValue());
    }
}
