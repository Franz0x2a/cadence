package com.cadence.api.reminder;

@FunctionalInterface
public interface Notifier {

    void send(NotificationMessage message);

    default boolean isConfigured() {
        return true;
    }

    record NotificationMessage(String title, String body) {
    }
}
