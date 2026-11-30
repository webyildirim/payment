package com.webyildirim.payment.adapter.in.rest;

import static com.webyildirim.payment.TestTokens.given;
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

    private static String newPaymentWithReference(String reference) {
        return given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("{\"amount\": \"10.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"tok_visa\", \"externalReference\": \"" + reference + "\"}")
                .when().post("/payments")
                .then().statusCode(201)
                .body("externalReference", equalTo(reference))
                .extract().path("id");
    }

    @Test
    void a_payment_created_with_a_reference_shows_it_and_is_found_by_it() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        String first = newPaymentWithReference(ref);
        String second = newPaymentWithReference(ref);

        given().when().get("/payments/" + first)
                .then().statusCode(200).body("externalReference", equalTo(ref));
        given().queryParam("externalReference", ref)
                .when().get("/payments")
                .then().statusCode(200)
                .body("items.size()", equalTo(2))
                .body("items.id", org.hamcrest.Matchers.containsInAnyOrder(first, second))
                .body("page", equalTo(0))
                .body("size", equalTo(50))
                .body("hasNext", equalTo(false));
    }

    @Test
    void paging_by_size_reports_hasNext() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        newPaymentWithReference(ref);
        newPaymentWithReference(ref);
        newPaymentWithReference(ref);

        given().queryParam("externalReference", ref).queryParam("size", 2)
                .when().get("/payments")
                .then().statusCode(200).body("items.size()", equalTo(2)).body("hasNext", equalTo(true));
        given().queryParam("externalReference", ref).queryParam("size", 2).queryParam("page", 1)
                .when().get("/payments")
                .then().statusCode(200).body("items.size()", equalTo(1)).body("hasNext", equalTo(false));
    }

    @Test
    void an_unknown_reference_is_an_empty_page_not_a_404() {
        given().queryParam("externalReference", "NO-SUCH-" + java.util.UUID.randomUUID())
                .when().get("/payments")
                .then().statusCode(200).body("items.size()", equalTo(0)).body("hasNext", equalTo(false));
    }

    @Test
    void the_list_needs_a_filter_and_sane_paging() {
        given().when().get("/payments")
                .then().statusCode(400).contentType(PROBLEM)
                .body("type", equalTo("urn:problem:validation"))
                .body("errors.field", org.hamcrest.Matchers.hasItem("filter"));
        given().queryParam("externalReference", "ORD-1").queryParam("size", 0).when().get("/payments")
                .then().statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("size"));
        given().queryParam("externalReference", "ORD-1").queryParam("size", 101).when().get("/payments")
                .then().statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("size"));
        given().queryParam("externalReference", "ORD-1").queryParam("page", -1).when().get("/payments")
                .then().statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("page"));
    }

    @Test
    void a_reference_with_a_space_or_over_100_characters_is_a_400_on_create() {
        for (String bad : new String[] {"has space", "x".repeat(101)}) {
            given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                    .body("{\"amount\": \"10.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"tok_visa\", \"externalReference\": \"" + bad + "\"}")
                    .when().post("/payments")
                    .then().statusCode(400).contentType(PROBLEM)
                    .body("errors.field", org.hamcrest.Matchers.hasItem("externalReference"));
        }
    }

    @Test
    void the_same_key_with_another_reference_is_422() {
        String key = java.util.UUID.randomUUID().toString();
        String body = "{\"amount\": \"10.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"tok_visa\", \"externalReference\": \"%s\"}";
        given().contentType(ContentType.JSON).header("Idempotency-Key", key).body(body.formatted("ORD-A"))
                .when().post("/payments").then().statusCode(201);
        given().contentType(ContentType.JSON).header("Idempotency-Key", key).body(body.formatted("ORD-B"))
                .when().post("/payments")
                .then().statusCode(422).body("type", equalTo("urn:problem:idempotency-key-reused"));
    }

    @Test
    void payments_can_be_listed_by_creation_time() {
        String ref = "ORD-" + java.util.UUID.randomUUID();
        String id = newPaymentWithReference(ref);
        java.time.Instant now = java.time.Instant.now();

        given().queryParam("createdFrom", now.minusSeconds(3600).toString()).queryParam("createdTo", now.plusSeconds(3600).toString())
                .queryParam("size", 100)
                .when().get("/payments")
                .then().statusCode(200)
                .body("items.id", org.hamcrest.Matchers.hasItem(id));
        given().queryParam("createdFrom", now.minusSeconds(3600).toString()).queryParam("externalReference", ref)
                .when().get("/payments")
                .then().statusCode(200).body("items.size()", equalTo(1));
        given().queryParam("createdFrom", now.plusSeconds(3600).toString())
                .when().get("/payments")
                .then().statusCode(200).body("items.size()", equalTo(0));
    }

    @Test
    void a_bad_time_or_an_empty_range_is_a_400_naming_the_field() {
        given().queryParam("createdFrom", "yesterday").when().get("/payments")
                .then().statusCode(400).contentType(PROBLEM)
                .body("type", equalTo("urn:problem:validation"))
                .body("errors.field", org.hamcrest.Matchers.hasItem("createdFrom"));
        given().queryParam("createdFrom", "2026-11-30T12:00:00Z").queryParam("createdTo", "2026-11-30T12:00:00Z")
                .when().get("/payments")
                .then().statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("createdTo"));
    }

    @jakarta.inject.Inject
    com.webyildirim.payment.application.ExchangeRates exchangeRates;

    @Test
    void a_payment_shows_its_value_in_the_default_currency() {
        exchangeRates.refresh(); // the sandbox rates: 1 euro = 1.10 US dollars
        var response = given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("{\"amount\": \"110.00\", \"currency\": \"USD\", \"paymentMethodToken\": \"tok_visa\"}")
                .when().post("/payments")
                .then().statusCode(201)
                .body("amount", equalTo("110.00"))
                .body("amountInDefault", equalTo("100.00"))
                .body("defaultCurrency", equalTo("EUR"))
                .body("fxRate", equalTo("0.909090909091"))
                .body("fxRateDate", notNullValue())
                .extract();

        given().when().get("/payments/" + response.path("id"))
                .then().statusCode(200).body("amountInDefault", equalTo("100.00")).body("defaultCurrency", equalTo("EUR"));
    }

    @Test
    void a_currency_without_a_rate_gives_a_payment_without_a_conversion_not_an_error() {
        exchangeRates.refresh();
        given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body("{\"amount\": \"100\", \"currency\": \"ISK\", \"paymentMethodToken\": \"tok_visa\"}")
                .when().post("/payments")
                .then().statusCode(201)
                .body("status", equalTo("PENDING"))
                .body("amountInDefault", org.hamcrest.Matchers.nullValue())
                .body("defaultCurrency", org.hamcrest.Matchers.nullValue());
    }
}
