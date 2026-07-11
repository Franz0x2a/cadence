package com.cadence.api.config;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "cadence")
public interface CadenceConfig {

    Db db();

    App app();

    Cookie cookie();

    Admin admin();

    Telegram telegram();

    Reminder reminder();

    interface Db {
        String path();
    }

    interface App {
        String timezone();
    }

    interface Cookie {
        String name();
    }

    interface Admin {
        Optional<String> email();

        Optional<String> password();

        boolean reset();
    }

    interface Telegram {
        Optional<String> botToken();

        Optional<String> chatId();
    }

    interface Reminder {
        boolean enabled();
    }
}
