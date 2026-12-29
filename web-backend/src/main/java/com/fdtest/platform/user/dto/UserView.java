package com.fdtest.platform.user.dto;

import com.fdtest.platform.user.User;

import java.time.LocalDateTime;

public record UserView(Long id, String username, String nickname, String role,
                       boolean enabled, LocalDateTime createdAt) {

    public static UserView from(User user) {
        return new UserView(user.getId(), user.getUsername(), user.getNickname(),
                user.getRole(), user.isEnabled(), user.getCreatedAt());
    }
}
