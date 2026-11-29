package com.webyildirim.payment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class HealthIT {

    @Test
    void the_service_reports_itself_alive() {
        given().when().get("/q/health/live")
                .then().statusCode(200).body("status", is("UP"));
    }
}
