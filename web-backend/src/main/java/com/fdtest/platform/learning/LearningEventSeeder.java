package com.fdtest.platform.learning;

import com.fdtest.platform.user.User;
import com.fdtest.platform.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class LearningEventSeeder implements ApplicationRunner {

    private final LearningEventRepository repository;
    private final LearningEventService service;
    private final UserRepository userRepository;
    private final boolean enabled;

    public LearningEventSeeder(LearningEventRepository repository, LearningEventService service,
                               UserRepository userRepository,
                               @Value("${app.mock.learning-events-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.service = service;
        this.userRepository = userRepository;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || repository.count() > 0) {
            return;
        }
        Optional<User> admin = userRepository.findByUsername("admin");
        Optional<User> tester = userRepository.findByUsername("tester01");
        admin.ifPresent(this::seedAdmin);
        tester.ifPresent(this::seedTester);
    }

    private void seedAdmin(User user) {
        LocalDateTime base = LocalDateTime.now().minusHours(3);
        record(user, "page_view", "sqli-java-spring", Map.of(
                "page", "/scenarios/sqli-java-spring", "referrer", "/scenarios"), "info", null,
                null, base);
        record(user, "challenge_submit", "sqli-java-spring",
                "' OR '1'='1", "fail", false, "inst-demo-admin", base.plusMinutes(4));
        record(user, "flag_success", "sqli-java-spring",
                "flag{demo_admin_sqli_4c9e}", "success", true, "inst-demo-admin", base.plusMinutes(6));
        record(user, "page_view", "xss-java-spring", Map.of(
                "page", "/scenarios/xss-java-spring", "referrer", "/scenarios"), "info", null,
                null, base.plusMinutes(10));
    }

    private void seedTester(User user) {
        LocalDateTime base = LocalDateTime.now().minusMinutes(45);
        record(user, "page_view", "sqli-java-spring", Map.of(
                "page", "/scenarios/sqli-java-spring", "referrer", "/scenarios"), "info", null,
                null, base);
        record(user, "challenge_submit", "sqli-java-spring",
                "' OR '1'='1", "fail", false, "inst-demo-tester", base.plusMinutes(5));
        record(user, "hint_use", "sqli-java-spring", Map.of(
                "level", 1,
                "hintCount", 1,
                "message", "为什么 UNION SELECT 一直报错？",
                "hint", "先确认列数是否与页面回显列数一致。"), "info", null,
                "inst-demo-tester", base.plusMinutes(7));
        record(user, "ai_chat", "sqli-java-spring", Map.of(
                "message", "为什么 UNION SELECT 一直报错？",
                "answer", "先判断原查询返回的列数，再让 UNION SELECT 的列数保持一致。"), "info", null,
                "inst-demo-tester", base.plusMinutes(8));
        record(user, "challenge_submit", "sqli-java-spring",
                "' UNION SELECT 1,2,3-- ", "fail", false, "inst-demo-tester", base.plusMinutes(10));
        record(user, "challenge_submit", "sqli-java-spring",
                "' UNION SELECT username,password,3 FROM sys_user-- ", "fail", false,
                "inst-demo-tester", base.plusMinutes(12));
        record(user, "flag_success", "sqli-java-spring",
                "flag{demo_tester_sqli_7c1a}", "success", true, "inst-demo-tester", base.plusMinutes(15));
        record(user, "page_view", "xss-java-spring", Map.of(
                "page", "/scenarios/xss-java-spring", "referrer", "/scenarios"), "info", null,
                null, base.plusMinutes(18));
        record(user, "ai_chat", "xss-java-spring", Map.of(
                "message", "XSS 场景应该从哪里入手？",
                "answer", "先观察输入被渲染到 HTML 的什么位置，再判断上下文需要的闭合方式。"), "info", null,
                "inst-demo-tester", base.plusMinutes(20));
        record(user, "challenge_submit", "xss-java-spring",
                "<script>alert(1)</script>", "fail", false, "inst-demo-tester", base.plusMinutes(22));
        record(user, "agent_complete", "xss-java-spring", Map.of(
                "hintCount", 3,
                "report", "1. 判断输出上下文\n2. 选择事件属性并构造闭合\n3. 验证脚本是否执行"), "info", null,
                "inst-demo-tester", base.plusMinutes(25));
    }

    private void record(User user, String type, String sceneId, Object payload, String result,
                        Boolean passed, String instanceId, LocalDateTime time) {
        service.record(user.getId(), user.getUsername(), sceneId, type, payload, result, passed,
                instanceId, "web-backend", time, null);
    }
}