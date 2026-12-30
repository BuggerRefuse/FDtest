package com.cnsrange.jwt.controller;

import com.cnsrange.jwt.config.JwtAuthFilter;
import com.cnsrange.jwt.service.JwtService;
import com.cnsrange.jwt.service.UserService;
import com.cnsrange.jwt.service.UserService.Account;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录签发 JWT、查询当前令牌对应的身份。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(String username, String password) {}

    private final UserService userService;
    private final JwtService jwtService;

    public AuthController(UserService userService, JwtService jwtService) {
        this.userService = userService;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody(required = false) LoginRequest request) {
        if (request == null || request.username() == null || request.password() == null) {
            return ResponseEntity.badRequest()
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "请输入用户名和密码。"));
        }
        Optional<Account> account = userService.authenticate(request.username(), request.password());
        if (account.isEmpty()) {
            return ResponseEntity.status(401)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "用户名或密码不正确。"));
        }
        Account acc = account.get();
        String token = jwtService.issue(acc.username(), acc.role(), acc.uid());

        Map<String, Object> user = new LinkedHashMap<>();
        user.put("uid", acc.uid());
        user.put("username", acc.username());
        user.put("displayName", acc.displayName());
        user.put("role", acc.role());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", token);
        body.put("tokenType", "Bearer");
        body.put("expiresInSeconds", jwtService.expirationSeconds());
        body.put("user", user);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /**
     * 返回当前令牌解析出的身份声明。
     *
     * <p>注意：这里的 {@code role} 直接来自令牌声明（{@link JwtAuthFilter} 只是把
     * {@code JwtService.parse} 的结果放进请求属性），服务端没有独立的角色数据源可对照。</p>
     */
    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(
            @RequestAttribute(name = JwtAuthFilter.ATTR_UID, required = false) Integer uid,
            @RequestAttribute(name = JwtAuthFilter.ATTR_SUBJECT, required = false) String subject,
            @RequestAttribute(name = JwtAuthFilter.ATTR_ROLE, required = false) String role) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("uid", uid);
        user.put("username", subject);
        user.put("role", role);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("user", user));
    }
}