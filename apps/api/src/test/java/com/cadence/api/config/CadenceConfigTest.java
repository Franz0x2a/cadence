package com.cadence.api.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;

@QuarkusTest
@TestProfile(CadenceConfigTest.Profile.class)
class CadenceConfigTest {

    @Inject
    CadenceConfig config;

    @Test
    void mapsRuntimeConfiguration() {
        assertTrue(config.db().path().matches("target/cadence-test-[0-9a-f-]+\\.db"));
        assertEquals("UTC", config.app().timezone());
        assertEquals("test_session", config.cookie().name());
        assertTrue(config.admin().email().isEmpty());
        assertTrue(config.admin().password().isEmpty());
        assertFalse(config.admin().reset());
        assertTrue(config.telegram().botToken().isEmpty());
        assertTrue(config.telegram().chatId().isEmpty());
        assertFalse(config.reminder().enabled());
    }

    public static class Profile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "cadence.app.timezone", "UTC",
                    "cadence.cookie.name", "test_session",
                    "cadence.admin.email", "",
                    "cadence.admin.password", "",
                    "cadence.admin.reset", "false",
                    "cadence.telegram.bot-token", "",
                    "cadence.telegram.chat-id", "",
                    "cadence.reminder.enabled", "false");
        }
    }
}
