package com.cadence.api.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class SpaFallbackResourceTest {

    private static final String INDEX_MARKER = "cadence-test-spa-index";

    @Test
    void servesThePackagedIndexForRootLoginAndExtensionlessAppRoutes() {
        assertIndex("/");
        assertIndex("/login");
        assertIndex("/app");
        assertIndex("/app/inbox");
        assertIndex("/app/lists/personal");
    }

    @Test
    void leavesApiAssetsAndFileExtensionPathsAsReal404Responses() {
        assertNotFound("/api/not-found");
        assertNotFound("/assets/not-found.js");
        assertNotFound("/favicon.ico");
        assertNotFound("/reports/missing.pdf");
        assertNotFound("/app/missing.js");
    }

    private static void assertIndex(String path) {
        given().when().get(path).then()
                .statusCode(200)
                .contentType("text/html")
                .body(containsString(INDEX_MARKER));
    }

    private static void assertNotFound(String path) {
        given().when().get(path).then()
                .statusCode(404)
                .body(not(containsString(INDEX_MARKER)));
    }
}
