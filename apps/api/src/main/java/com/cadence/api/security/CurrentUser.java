package com.cadence.api.security;

import com.cadence.api.error.ApiException;

import jakarta.enterprise.context.RequestScoped;

@RequestScoped
public class CurrentUser {

    private String userId;

    public String userId() {
        if (userId == null) {
            throw new ApiException(401, "Unauthorized");
        }
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }
}
