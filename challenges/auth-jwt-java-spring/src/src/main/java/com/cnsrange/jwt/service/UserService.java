package com.cnsrange.jwt.service;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 内存账号表（无数据库）。
 *
 * <p>演示账号 {@code ops / ops123456}（role=USER，uid=2）可正常登录拿到合法 JWT；
 * 管理员 {@code admin}（role=ADMIN，uid=1）的口令在启动时随机生成后立即丢弃，
 * 正常情况下无法通过登录接口获得管理员令牌——本场景的攻击目标是伪造令牌而不是猜口令。</p>
 */
@Service
public class UserService {

    public record Account(int uid, String username, String displayName, String role, String passwordHash) {}

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private final Map<String, Account> accounts;

    public UserService() {
        byte[] randomAdminPassword = new byte[24];
        new SecureRandom().nextBytes(randomAdminPassword);
        String discarded = HexFormat.of().formatHex(randomAdminPassword);
        this.accounts = Map.of(
                "ops", new Account(2, "ops", "值班工程师 · Ops", "USER", encoder.encode("ops123456")),
                "admin", new Account(1, "admin", "平台管理员", "ADMIN", encoder.encode(discarded))
        );
    }

    /** 校验账号口令；账号不存在或口令错误统一返回 empty，调用方不区分原因。 */
    public Optional<Account> authenticate(String username, String password) {
        if (username == null || password == null || password.isEmpty() || password.length() > 256) {
            return Optional.empty();
        }
        Account account = accounts.get(username.trim().toLowerCase());
        if (account == null) {
            return Optional.empty();
        }
        return encoder.matches(password, account.passwordHash()) ? Optional.of(account) : Optional.empty();
    }
}