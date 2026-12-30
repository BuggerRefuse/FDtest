package com.cnsrange.idor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * CNS-A 场景 7：云订单中心（越权访问 / IDOR 教学靶场）。
 *
 * <p>应用仅用于本地隔离环境中的安全教学，后端订单详情接口故意缺少归属校验。</p>
 */
@SpringBootApplication
public class IdorApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdorApplication.class, args);
    }

    /** BCrypt 慢哈希，用于登录口令校验；不引入完整的 Spring Security 过滤链。 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
