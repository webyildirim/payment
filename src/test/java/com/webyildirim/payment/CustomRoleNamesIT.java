package com.webyildirim.payment;

import static io.restassured.RestAssured.given;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The names of the permissions are settings (ADR-0011), so that they can match the groups an identity provider
 * already has. Here they are renamed, and the old names must stop working.
 */
@QuarkusTest
@TestProfile(CustomRoleNamesIT.Renamed.class)
class CustomRoleNamesIT {

    public static class Renamed implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "payment.security.role.read", "reporters",
                    "payment.security.role.create", "cashiers",
                    "payment.security.role.refund", "supervisors");
        }
    }

    private static final String BODY = "{\"amount\": \"10.00\", \"currency\": \"EUR\", \"paymentMethodToken\": \"tok_visa\"}";

    private static int create(String token) {
        return TestTokens.withToken(token).contentType(ContentType.JSON).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(BODY).when().post("/payments").then().extract().statusCode();
    }

    @Test
    void the_renamed_roles_work_and_the_old_names_are_refused() {
        org.assertj.core.api.Assertions.assertThat(create(TestTokens.valid("cashiers"))).isEqualTo(201);
        org.assertj.core.api.Assertions.assertThat(create(TestTokens.valid(TestTokens.CREATE))).as("the old name").isEqualTo(403);

        given().header("Authorization", "Bearer " + TestTokens.valid("reporters"))
                .queryParam("externalReference", "ORD-1").when().get("/payments").then().statusCode(200);
        given().header("Authorization", "Bearer " + TestTokens.valid(TestTokens.READ))
                .queryParam("externalReference", "ORD-1").when().get("/payments").then().statusCode(403);

        given().header("Authorization", "Bearer " + TestTokens.valid("supervisors"))
                .when().post("/payments/7d3f1d0e-2f7a-4d55-9a57-3c1c7f0e0d11/refund").then().statusCode(404);
        given().header("Authorization", "Bearer " + TestTokens.valid(TestTokens.REFUND))
                .when().post("/payments/7d3f1d0e-2f7a-4d55-9a57-3c1c7f0e0d11/refund").then().statusCode(403);
    }
}
