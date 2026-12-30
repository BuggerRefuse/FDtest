package com.cnsrange.csrf;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CNS-A 场景 8：CSRF 教学靶场。
 *
 * <p>业务形态是一个浅色的「反馈中心」：用户提交待管理员预览的 HTML 反馈内容，
 * 应用内的管理员机器人用 HtmlUnit 无头浏览器登录后，从另一个端口加载预览页面。</p>
 *
 * <p><strong>教学声明：</strong>本应用故意缺少 CSRF token / Origin 校验，仅用于本地隔离环境教学。</p>
 */
@SpringBootApplication
public class CsrfApplication {

    public static void main(String[] args) {
        SpringApplication.run(CsrfApplication.class, args);
    }
}
