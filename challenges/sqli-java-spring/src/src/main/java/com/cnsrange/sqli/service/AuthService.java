package com.cnsrange.sqli.service;

import com.cnsrange.sqli.model.LoginUser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 认证服务。
 *
 * <p>【故意保留的漏洞】authenticate() 直接把用户提交的 username / password
 * 用字符串拼接进 SQL，再交给 Statement 执行，属于典型的 SQL 注入（OWASP A03:2021）。</p>
 *
 * <p>【修复方式】见 README「修复对照」：改为参数化查询（JdbcTemplate 的 ? 占位符 /
 * PreparedStatement / MyBatis #{}），并对密码使用 BCrypt 等慢哈希校验。</p>
 */
@Service
public class AuthService {

    public static final String SESSION_KEY = "loginUser";

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final JdbcTemplate jdbcTemplate;

    public AuthService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 漏洞点 1：登录接口 SQL 注入（字符串拼接）。
     *
     * <p>示例 payload：用户名 {@code admin' or '1'='1}，密码任意。</p>
     */
    public Optional<LoginUser> authenticate(String username, String password) {
        // ===== 故意不安全的写法：请勿在生产环境模仿 =====
        String sql = "SELECT id, username, display_name, role FROM users "
                + "WHERE username = '" + username + "' AND password = '" + password + "'";

        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
            if (rows.isEmpty()) {
                return Optional.empty();
            }
            Map<String, Object> row = rows.get(0);
            LoginUser user = new LoginUser(
                    ((Number) row.get("id")).longValue(),
                    String.valueOf(row.get("username")),
                    String.valueOf(row.get("display_name")),
                    String.valueOf(row.get("role")));
            return Optional.of(user);
        } catch (DataAccessException ex) {
            // 登录失败统一提示，避免向登录页泄露数据库错误细节
            log.warn("login query failed: {}", ex.getMostSpecificCause().getMessage());
            return Optional.empty();
        }
    }
}
