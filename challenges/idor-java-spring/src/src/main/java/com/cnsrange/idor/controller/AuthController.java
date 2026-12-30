package com.cnsrange.idor.controller;

import com.cnsrange.idor.model.LoginUser;
import com.cnsrange.idor.service.AuthService;
import com.cnsrange.idor.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录、登出与当前会话接口。
 *
 * <ul>
 *   <li>POST /login  表单登录；成功 302 → /orders，失败 302 → /?error=1</li>
 *   <li>POST /logout 销毁会话后 302 → /?error=loggedout</li>
 *   <li>GET  /api/me 已登录返回用户摘要，未登录 401</li>
 * </ul>
 */
@RestController
public class AuthController {

    private final AuthService authService;
    private final SessionService sessionService;

    public AuthController(AuthService authService, SessionService sessionService) {
        this.authService = authService;
        this.sessionService = sessionService;
    }

    @PostMapping("/login")
    public ResponseEntity<Void> login(
            @RequestParam(name = "username", defaultValue = "") String username,
            @RequestParam(name = "password", defaultValue = "") String password,
            HttpServletRequest request) {
        Optional<LoginUser> user = authService.authenticate(username, password);
        if (user.isEmpty()) {
            return redirect("/?error=1");
        }
        sessionService.signIn(request, user.get());
        return redirect("/orders");
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        sessionService.signOut(request);
        return redirect("/?error=loggedout");
    }

    @GetMapping("/api/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        LoginUser user = sessionService.currentUser(request);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "未登录或会话已过期"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", user.id());
        body.put("username", user.username());
        body.put("displayName", user.displayName());
        body.put("role", user.role());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(location))
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
