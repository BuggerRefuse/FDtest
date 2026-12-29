package com.cnsrange.sqli;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CNS-A 靶场场景 1：SQL 注入（Java / Spring Boot / Tomcat / MySQL）。
 *
 * <p>警告：本应用为网络安全教学靶场，故意包含 SQL 注入漏洞，禁止部署到公网或生产环境。</p>
 */
@SpringBootApplication
public class SqliApplication {

    public static void main(String[] args) {
        SpringApplication.run(SqliApplication.class, args);
    }
}
