package com.cnsrange.ssrf;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CNS-A 靶场场景 4：链接预览工具（故意存在 SSRF 漏洞，仅用于隔离教学环境）。
 */
@SpringBootApplication
public class SsrfPreviewApplication {

    public static void main(String[] args) {
        SpringApplication.run(SsrfPreviewApplication.class, args);
    }
}
