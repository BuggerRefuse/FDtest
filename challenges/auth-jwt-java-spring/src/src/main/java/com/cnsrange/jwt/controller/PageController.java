package com.cnsrange.jwt.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 页面路由：登录页与运维控制台页。
 *
 * <p>HTML 模板放在 {@code classpath:/pages/} 而不是静态资源目录，避免直接以静态文件方式
 * 访问；页面本身不含任何敏感数据，所有业务数据都必须携带 Bearer 令牌从 {@code /api/**} 获取。</p>
 */
@Controller
public class PageController {

    private final Resource loginPage;
    private final Resource consolePage;

    public PageController(
            @Value("classpath:pages/login.html") Resource loginPage,
            @Value("classpath:pages/console.html") Resource consolePage) {
        this.loginPage = loginPage;
        this.consolePage = consolePage;
    }

    @GetMapping("/")
    public ResponseEntity<byte[]> index() {
        return html(loginPage);
    }

    @GetMapping("/console")
    public ResponseEntity<byte[]> console() {
        return html(consolePage);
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
}