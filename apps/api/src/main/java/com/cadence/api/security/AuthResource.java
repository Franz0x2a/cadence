package com.cadence.api.security;

import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import com.cadence.api.error.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

@Path("/api/auth")
@Produces(MediaType.APPLICATION_JSON)
public class AuthResource {

    private static final Pattern EMAIL = Pattern.compile(
            "^(?!\\.)(?!.*\\.\\.)([A-Z0-9_'+\\-.]*)[A-Z0-9_+-]@([A-Z0-9][A-Z0-9-]*\\.)+[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE);

    private final String cookieName;
    private final ObjectReader loginPayloadReader;
    private final AuthService auth;
    private final SessionService sessions;
    private final CurrentUser currentUser;

    @Inject
    public AuthResource(
            @ConfigProperty(name = "cadence.cookie.name") String cookieName,
            ObjectMapper objectMapper,
            AuthService auth,
            SessionService sessions,
            CurrentUser currentUser) {
        this.cookieName = cookieName;
        this.loginPayloadReader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.auth = auth;
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @POST
    @Path("/login")
    public Response login(String body, @Context UriInfo uriInfo) {
        LoginPayload payload = parseLoginPayload(body);
        LoginResult result = auth.login(payload.email(), payload.password())
                .orElseThrow(() -> new ApiException(401, "Invalid email or password"));

        NewCookie cookie = new NewCookie.Builder(cookieName)
                .value(result.session().token())
                .version(0)
                .path("/")
                .expiry(Date.from(Instant.parse(result.session().expiresAt())))
                .secure(shouldUseSecureCookie(uriInfo.getRequestUri()))
                .httpOnly(true)
                .sameSite(NewCookie.SameSite.LAX)
                .build();

        return Response.ok(Map.of("user", result.user())).cookie(cookie).build();
    }

    @POST
    @Path("/logout")
    public Response logout(@Context HttpHeaders headers, @Context UriInfo uriInfo) {
        Cookie cookie = headers.getCookies().get(cookieName);
        if (cookie != null) {
            sessions.delete(cookie.getValue());
        }

        NewCookie clearedCookie = new NewCookie.Builder(cookieName)
                .value("")
                .version(0)
                .path("/")
                .maxAge(0)
                .secure(shouldUseSecureCookie(uriInfo.getRequestUri()))
                .sameSite(NewCookie.SameSite.LAX)
                .build();
        return Response.ok(Map.of("ok", true)).cookie(clearedCookie).build();
    }

    @GET
    @Path("/me")
    @Authenticated
    public Response me() {
        AuthUserDto user = auth.getUser(currentUser.userId())
                .orElseThrow(() -> new ApiException(401, "Unauthorized"));
        return Response.ok(Map.of("user", user)).build();
    }

    public static boolean shouldUseSecureCookie(URI requestUri) {
        String host = Optional.ofNullable(requestUri.getHost()).orElse("").toLowerCase(Locale.ROOT);
        boolean plainHttp = "http".equalsIgnoreCase(requestUri.getScheme());
        boolean loopbackHost = "localhost".equals(host) || "127.0.0.1".equals(host);
        return !(plainHttp && loopbackHost);
    }

    private LoginPayload parseLoginPayload(String body) {
        try {
            JsonNode payload = loginPayloadReader.readTree(body);
            if (payload == null || !payload.isObject()) {
                throw invalidPayload();
            }

            JsonNode email = payload.get("email");
            JsonNode password = payload.get("password");
            if (email == null || !email.isTextual()
                    || password == null || !password.isTextual()
                    || password.textValue().isEmpty()
                    || !EMAIL.matcher(email.textValue()).matches()) {
                throw invalidPayload();
            }
            return new LoginPayload(email.textValue(), password.textValue());
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalidPayload();
        }
    }

    private static ApiException invalidPayload() {
        return new ApiException(400, "Invalid login payload");
    }

    private record LoginPayload(String email, String password) {
    }
}
