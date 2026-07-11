package com.cadence.api.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class HealthResourceTest {

    @Test
    void returnsHealthyApiStatus() {
        given()
                .when().get("/api/health")
                .then()
                .statusCode(200)
                .body("ok", is(true));
    }

    @Test
    void preservesRealNotFoundResponses() {
        given()
                .when().get("/api/not-found")
                .then()
                .statusCode(404);
    }
}
