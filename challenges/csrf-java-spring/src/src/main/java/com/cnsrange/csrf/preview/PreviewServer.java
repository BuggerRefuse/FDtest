package com.cnsrange.csrf.preview;

import com.cnsrange.csrf.model.Submission;
import com.cnsrange.csrf.service.SubmissionService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 仅监听容器回环地址的不可信 HTML 预览服务。
 *
 * <p>监听端口刻意不同于主应用（18081 vs 8080），但仍然使用 127.0.0.1 主机。
 * 浏览器通过端口区分源（跨源），而 Cookie 不区分端口，因此管理员已登录 8080
 * 的 Cookie 会在顶层导航到 8080 时被发送。这正是本场景演示 CSRF 的浏览器条件。</p>
 */
@Component
public class PreviewServer {

    private static final Logger log = LoggerFactory.getLogger(PreviewServer.class);
    private final SubmissionService submissions;
    private final int port;
    private HttpServer server;
    private ExecutorService executor;

    public PreviewServer(SubmissionService submissions,
                         @Value("${range.preview-port:18081}") int port) {
        this.submissions = submissions;
        this.port = port;
    }

    @PostConstruct
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        server.createContext("/preview/", this::handle);
        executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "preview-http");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.start();
        log.info("内部反馈预览服务已启动：127.0.0.1:{}（不发布宿主端口）", port);
    }

    @PreDestroy
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "Method Not Allowed");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String prefix = "/preview/";
            if (!path.startsWith(prefix)) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            String[] parts = path.substring(prefix.length()).split("/", -1);
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            Submission submission = submissions.findForPreview(parts[0], parts[1]);
            if (submission == null) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            byte[] body = submission.getContent().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.getResponseHeaders().set("Referrer-Policy", "unsafe-url");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        } catch (Exception e) {
            log.warn("预览请求处理失败：{}", e.getClass().getSimpleName());
            try {
                sendText(exchange, 404, "Not Found");
            } catch (IOException ignored) {
                // 响应可能已发送，直接关闭连接。
            }
        } finally {
            exchange.close();
        }
    }

    private static void sendText(HttpExchange exchange, int status, String message) throws IOException {
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
