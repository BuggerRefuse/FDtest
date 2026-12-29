package com.cnsrange.jwt;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CNS-A 场景 13：Lumen 运维控制台（身份验证失效 / JWT 验签绕过教学靶场）。
 *
 * <p>应用仅用于本地隔离环境中的安全教学：JWT 解析逻辑故意信任令牌头中的 {@code alg}，
 * 允许 {@code alg=none} 的无签名令牌通过校验，管理接口直接按令牌里的 {@code role} 声明授权。</p>
 */
@SpringBootApplication
public class AuthJwtApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthJwtApplication.class, args);
    }
}