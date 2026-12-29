package com.fdtest.platform.user.dto;

public record AuthResponse(String token, String tokenType, long expiresInSeconds, UserView user) {
}
