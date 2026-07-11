package com.cadence.api.security;

import com.cadence.api.error.ApiException;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.ext.Provider;

@Provider
@Authenticated
@Priority(Priorities.AUTHENTICATION)
public class SessionAuthFilter implements ContainerRequestFilter {

    private final String cookieName;
    private final SessionService sessions;
    private final CurrentUser currentUser;

    @Inject
    public SessionAuthFilter(
            @ConfigProperty(name = "cadence.cookie.name") String cookieName,
            SessionService sessions,
            CurrentUser currentUser) {
        this.cookieName = cookieName;
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @Override
    public void filter(ContainerRequestContext requestContext) {
        Cookie cookie = requestContext.getCookies().get(cookieName);
        if (cookie == null) {
            throw unauthorized();
        }

        String userId = sessions.findUserId(cookie.getValue()).orElseThrow(SessionAuthFilter::unauthorized);
        currentUser.setUserId(userId);
    }

    private static ApiException unauthorized() {
        return new ApiException(401, "Unauthorized");
    }
}
