package com.cnsrange.sqli.controller;

import com.cnsrange.sqli.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 漏洞点 2：资产查询接口 SQL 注入（字符串拼接 + UNION 注入）。
 *
 * <p>需要登录会话。正常入口是 {@code /api/assets?id=1}；
 * 攻击入口示例：{@code /api/assets?id=-1 UNION SELECT 1,flag,3,4 FROM secret_flags-- -}</p>
 *
 * <p>【修复方式】使用 {@code jdbcTemplate.query(sql, ps -> ps.setLong(1, id), rowMapper)}
 * 预编译参数化查询，禁止把字符串拼接进 SQL。详见 README「修复对照」。</p>
 */
@RestController
public class AssetController {

    private final JdbcTemplate jdbcTemplate;

    public AssetController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/api/assets")
    public ResponseEntity<Map<String, Object>> getAsset(
            @RequestParam(name = "id", defaultValue = "1") String id,
            HttpServletRequest request) {

        Map<String, Object> body = new LinkedHashMap<>();
        if (!isLoggedIn(request)) {
            body.put("error", "未登录或会话已过期");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
        }

        // ===== 故意不安全的写法：id 未做任何过滤，直接拼进 SQL =====
        String sql = "SELECT id, asset_name, category, owner FROM assets WHERE id = " + id;

        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
            body.put("query", sql);
            body.put("count", rows.size());
            body.put("data", rows);
            return ResponseEntity.ok(body);
        } catch (DataAccessException ex) {
            // 教学场景保留详细 SQL 报错，方便观察注入后的语法错误
            body.put("error", "SQL 执行失败");
            body.put("detail", ex.getMostSpecificCause().getMessage());
            body.put("query", sql);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
        }
    }

    private boolean isLoggedIn(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(AuthService.SESSION_KEY) != null;
    }
}
