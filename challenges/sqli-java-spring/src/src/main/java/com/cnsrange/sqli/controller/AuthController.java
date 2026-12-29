package com.cnsrange.sqli.controller;

import com.cnsrange.sqli.model.LoginUser;
import com.cnsrange.sqli.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录 / 会话接口。
 *
 * <ul>
 *   <li>POST /login     表单登录（浏览器使用），成功 302 → /dashboard，失败 302 → /?error=1</li>
 *   <li>POST /api/login JSON 登录（脚本 / Agent 使用）</li>
 *   <li>GET  /api/me    当前会话用户</li>
 *   <li>GET  /logout    退出登录</li>
 * </ul>
 */
@RestController
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Void> formLogin(
            @RequestParam(name = "username", defaultValue = "") String username,
            @RequestParam(name = "password", defaultValue = "") String password,
            HttpServletRequest request) {

        Optional<LoginUser> user = authService.authenticate(username, password);
        if (user.isEmpty()) {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/?error=1")).build();
        }
        establishSession(request, user.get());
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/dashboard")).build();
    }

    @PostMapping("/api/login")
    public ResponseEntity<Map<String, Object>> apiLogin(
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {

        String username = body == null ? "" : String.valueOf(body.getOrDefault("username", ""));
        String password = body == null ? "" : String.valueOf(body.getOrDefault("password", ""));
        Optional<LoginUser> user = authService.authenticate(username, password);
        if (user.isEmpty()) {
            Map<String, Object> fail = new LinkedHashMap<>();
            fail.put("success", false);
            fail.put("message", "用户名或密码错误");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(fail);
        }
        establishSession(request, user.get());
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("success", true);
        ok.put("user", user.get());
        return ResponseEntity.ok(ok);
    }

    @GetMapping("/api/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        LoginUser user = currentUser(request);
        if (user == null) {
            Map<String, Object> fail = new LinkedHashMap<>();
            fail.put("error", "未登录或会话已过期");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(fail);
        }
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("id", user.id());
        ok.put("username", user.username());
        ok.put("displayName", user.displayName());
        ok.put("role", user.role());
        return ResponseEntity.ok(ok);
    }

    @GetMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/?error=loggedout")).build();
    }

    private void establishSession(HttpServletRequest request, LoginUser user) {
        HttpSession session = request.getSession(true);
        // 防会话固定：登录成功后轮换 session id
        request.changeSessionId();
        session.setAttribute(AuthService.SESSION_KEY, user);
    }

    private LoginUser currentUser(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object value = session.getAttribute(AuthService.SESSION_KEY);
        return value instanceof LoginUser user ? user : null;
    }
}
