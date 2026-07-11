package com.cadence.api.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;

class ApplicationPropertiesContractTest {

    @Test
    void usesCadenceRuntimeEnvironmentVariables() throws IOException {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("application.properties")) {
            assertNotNull(input, "application.properties must be on the classpath");
            String properties = new String(input.readAllBytes(), UTF_8);

            assertAll(
                    () -> assertTrue(properties.contains(
                            "cadence.db.path=${CADENCE_DB_PATH:/data/cadence.db}")),
                    () -> assertTrue(properties.contains(
                            "cadence.app.timezone=${CADENCE_APP_TIMEZONE:Asia/Shanghai}")),
                    () -> assertTrue(properties.contains(
                            "cadence.cookie.name=${CADENCE_COOKIE_NAME:cadence_session}")),
                    () -> assertTrue(properties.contains(
                            "%test.cadence.db.path=target/cadence-test-${quarkus.uuid}.db")));
        }
    }
}
