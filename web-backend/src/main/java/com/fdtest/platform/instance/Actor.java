package com.fdtest.platform.instance;

import org.springframework.security.core.Authentication;

public record Actor(Long id, String username, String role) {

    public static Actor from(Authentication authentication) {
        Long id = (Long) authentication.getDetails();
        String role = authentication.getAuthorities().stream()
                .findFirst()
                .map(authority -> authority.getAuthority().replaceFirst("^ROLE_", ""))
                .orElse("USER");
        return new Actor(id, authentication.getName(), role);
    }
}