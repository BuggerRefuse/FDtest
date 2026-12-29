package com.cnsrange.idor.controller;

import com.cnsrange.idor.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 页面路由：登录页与受保护的订单页。
 *
 * <p>HTML 模板放在 {@code classpath:/pages/} 而不是静态资源目录，避免未登录用户直接请求
 * {@code /orders.html} 绕过页面级守卫。所有订单数据仍须由受保护的后端 API 提供。</p>
 */
@Controller
public class PageController {

    private final SessionService sessionService;
    private final Resource loginPage;
    private final Resource ordersPage;

    public PageController(
            SessionService sessionService,
            @Value("classpath:pages/login.html") Resource loginPage,
            @Value("classpath:pages/orders.html") Resource ordersPage) {
        this.sessionService = sessionService;
        this.loginPage = loginPage;
        this.ordersPage = ordersPage;
    }

    @GetMapping("/")
    public ResponseEntity<?> index(HttpServletRequest request) {
        if (sessionService.currentUser(request) != null) {
            return redirect("/orders");
        }
        return html(loginPage);
    }

    @GetMapping("/login")
    public ResponseEntity<Void> loginEntry() {
        return redirect("/");
    }

    @GetMapping("/orders")
    public ResponseEntity<?> orders(HttpServletRequest request) {
        if (sessionService.currentUser(request) == null) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create("/?error=login_required"))
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        return html(ordersPage);
    }

    private ResponseEntity<byte[]> html(Resource resource) {
        try {
            return ResponseEntity.ok()
                    .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                    .cacheControl(CacheControl.noStore())
                    .body(resource.getContentAsByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("page resource unavailable", ex);
        }
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(location))
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
