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
                            "cadence.admin.email=${CADENCE_ADMIN_EMAIL:}")),
                    () -> assertTrue(properties.contains(
                            "cadence.admin.password=${CADENCE_ADMIN_PASSWORD:}")),
                    () -> assertTrue(properties.contains(
                            "cadence.admin.reset=${CADENCE_ADMIN_RESET:false}")),
                    () -> assertTrue(properties.contains(
                            "cadence.telegram.bot-token=${CADENCE_TELEGRAM_BOT_TOKEN:}")),
                    () -> assertTrue(properties.contains(
                            "cadence.telegram.chat-id=${CADENCE_TELEGRAM_CHAT_ID:}")),
                    () -> assertTrue(properties.contains(
                            "cadence.reminder.enabled=${CADENCE_REMINDER_ENABLED:true}")),
                    () -> assertTrue(!properties.contains("SESSION_SECRET")),
                    () -> assertTrue(properties.contains(
                            "%test.cadence.db.path=target/cadence-test-${quarkus.uuid}.db")));
        }
    }
}
