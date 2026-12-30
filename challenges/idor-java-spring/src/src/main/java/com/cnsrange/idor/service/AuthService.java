package com.cnsrange.idor.service;

import com.cnsrange.idor.model.LoginUser;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 账号认证服务。
 *
 * <p>用户名通过 JDBC 占位符参数化查询，密码使用 BCrypt 慢哈希在应用层校验；
 * 本场景不包含 SQL 注入或认证绕过，登录失败统一返回空结果。</p>
 */
@Service
public class AuthService {

    private static final String FIND_USER_SQL =
            "SELECT id, username, password_hash, display_name, user_role "
                    + "FROM app_users WHERE username = ?";

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    public AuthService(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    public Optional<LoginUser> authenticate(String username, String rawPassword) {
        if (username == null || rawPassword == null) {
            return Optional.empty();
        }
        String normalizedUsername = username.trim();
        if (normalizedUsername.isEmpty() || rawPassword.isEmpty()
                || normalizedUsername.length() > 64 || rawPassword.length() > 128) {
            return Optional.empty();
        }

        List<UserRow> rows = jdbcTemplate.query(
                FIND_USER_SQL,
                (rs, rowNum) -> new UserRow(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("password_hash"),
                        rs.getString("display_name"),
                        rs.getString("user_role")),
                normalizedUsername);

        if (rows.isEmpty()) {
            return Optional.empty();
        }

        UserRow row = rows.get(0);
        if (!passwordEncoder.matches(rawPassword, row.passwordHash())) {
            return Optional.empty();
        }
        return Optional.of(new LoginUser(row.id(), row.username(), row.displayName(), row.role()));
    }

    private record UserRow(long id, String username, String passwordHash, String displayName, String role) {
    }
}
