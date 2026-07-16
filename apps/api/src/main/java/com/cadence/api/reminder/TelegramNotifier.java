package com.cadence.api.reminder;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import com.cadence.api.config.CadenceConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class TelegramNotifier implements Notifier {

    private static final URI DEFAULT_API_BASE = URI.create("https://api.telegram.org/");
    private static final int MAX_ERROR_BODY_LENGTH = 2000;

    private final String token;
    private final String chatId;
    private final HttpClient httpClient;
    private final URI apiBase;
    private final ObjectMapper objectMapper;

    @Inject
    public TelegramNotifier(CadenceConfig config, ObjectMapper objectMapper) {
        this(
                config.telegram().botToken().orElse(""),
                config.telegram().chatId().orElse(""),
                HttpClient.newHttpClient(),
                DEFAULT_API_BASE,
                objectMapper);
    }

    TelegramNotifier(
            String token,
            String chatId,
            HttpClient httpClient,
            URI apiBase,
            ObjectMapper objectMapper) {
        this.token = token;
        this.chatId = chatId;
        this.httpClient = httpClient;
        this.apiBase = apiBase;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isConfigured() {
        return !token.isEmpty() && !chatId.isEmpty();
    }

    @Override
    public void send(NotificationMessage message) {
        if (!isConfigured()) {
            throw new IllegalStateException("Telegram notifier is not configured");
        }

        String body;
        try {
            body = objectMapper.writeValueAsString(Map.of(
                    "chat_id", chatId,
                    "text", message.title() + "\n\n" + message.body(),
                    "disable_web_page_preview", true));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Unable to encode Telegram request");
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(endpoint())
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("Telegram configuration is invalid");
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Telegram sendMessage request was interrupted");
        } catch (IOException error) {
            throw new IllegalStateException("Telegram sendMessage request failed: " + sanitize(error.getMessage()));
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException(
                    "Telegram sendMessage failed with status " + response.statusCode() + ": "
                            + sanitize(response.body()));
        }
    }

    private URI endpoint() {
        String base = apiBase.toString();
        if (!base.endsWith("/")) {
            base += "/";
        }
        return URI.create(base + "bot" + token + "/sendMessage");
    }

    private String sanitize(String value) {
        String sanitized = value == null ? "" : value;
        if (!token.isEmpty()) {
            sanitized = sanitized.replace(token, "[REDACTED]");
        }
        return sanitized.length() <= MAX_ERROR_BODY_LENGTH
                ? sanitized
                : sanitized.substring(0, MAX_ERROR_BODY_LENGTH);
    }
}
