package com.fdtest.scheduler.auth;

import com.fdtest.scheduler.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class ActorResolver {

    public Actor resolve(HttpServletRequest request) {
        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            throw new ApiException(401, "unauthorized");
        }
        long parsedId;
        try {
            parsedId = Long.parseLong(userId.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(401, "unauthorized");
        }
        String username = request.getHeader("X-Username");
        String role = request.getHeader("X-User-Role");
        return new Actor(
                parsedId,
                username == null ? "" : username.trim(),
                role == null ? "" : role.trim());
    }
}