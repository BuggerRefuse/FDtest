package com.cnsrange.csrf.bot;

import com.cnsrange.csrf.model.Submission;
import com.cnsrange.csrf.service.AdminCredentialService;
import com.cnsrange.csrf.service.SubmissionService;
import jakarta.annotation.PreDestroy;
import org.htmlunit.BrowserVersion;
import org.htmlunit.HttpWebConnection;
import org.htmlunit.Page;
import org.htmlunit.SilentCssErrorHandler;
import org.htmlunit.WebClient;
import org.htmlunit.WebClientOptions;
import org.htmlunit.html.HtmlButton;
import org.htmlunit.html.HtmlForm;
import org.htmlunit.html.HtmlInput;
import org.htmlunit.html.HtmlPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 管理员预览机器人：使用 HtmlUnit 无头浏览器完成一次真实的「登录 → 预览 → 自动触发」流程。
 *
 * <p>每次处理一条新反馈时都会新建一个 WebClient（独立 Cookie Jar）：</p>
 * <ol>
 *   <li>用管理员登录页的表单以随机口令登录 <code>http://127.0.0.1:8080</code>，
 *       JSESSIONID 由浏览器 CookieManager 保存（HttpOnly，SameSite=Lax）；</li>
 *   <li>在同一个浏览器会话中访问
 *       <code>http://127.0.0.1:8080/admin/preview-context/{id}</code>，把当前反馈 id
 *       绑定到服务端会话，便于后续回执关联；</li>
 *   <li>访问仅监听容器回环地址的内部预览服务
 *       <code>http://127.0.0.1:18081/preview/{id}/{token}</code>，加载用户提交的 HTML；</li>
 *   <li>页面中的 JS（例如自动提交的跨端口表单）在浏览器内执行，目标请求会自动携带
 *       此前登录得到的会话 Cookie；服务端处理请求并记录回执。</li>
 * </ol>
 *
 * <p>机器人不读取、不转发管理员口令或 Cookie；口令只用于填写登录表单，Cookie 始终由
 * HtmlUnit 的 CookieManager 管理。日志不输出口令、Cookie 值、预览令牌或 Flag。</p>
 */
@Component
public class AdminPreviewBot {

    private static final Logger log = LoggerFactory.getLogger(AdminPreviewBot.class);

    private static final int MAX_ATTEMPTS = 2;
    private static final long WAIT_FOR_TRIGGER_MS = 3_500L;
    private static final String BROWSER_ENGINE = "HtmlUnit 4.20.0";
    private static final String USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36 CNS-AdminPreview/1.0 HtmlUnit/4.20.0";

    private final SubmissionService submissions;
    private final AdminCredentialService credentials;
    private final String appBaseUrl;
    private final String previewBaseUrl;
    private final int appPort;
    private final int previewPort;
    private final boolean enabled;

    private volatile boolean running;
    private Thread worker;

    public AdminPreviewBot(SubmissionService submissions,
                           AdminCredentialService credentials,
                           @Value("${range.app-base-url:http://127.0.0.1:8080}") String appBaseUrl,
                           @Value("${range.preview-port:18081}") int previewPort,
                           @Value("${range.bot.enabled:true}") boolean enabled) {
        this.submissions = submissions;
        this.credentials = credentials;
        this.appBaseUrl = stripTrailingSlash(appBaseUrl);
        this.previewPort = previewPort;
        this.previewBaseUrl = "http://127.0.0.1:" + previewPort;
        int parsedPort = URI.create(this.appBaseUrl).getPort();
        this.appPort = parsedPort > 0 ? parsedPort : 80;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!enabled) {
            log.info("管理员预览机器人已禁用（range.bot.enabled=false）");
            return;
        }
        if (running) {
            return;
        }
        running = true;
        worker = new Thread(this::runLoop, "admin-preview-bot");
        worker.setDaemon(true);
        worker.start();
        log.info("管理员预览机器人已启动：{} 无头浏览器，单并发；应用 {}，内部预览 {}，仅允许回环访问",
                BROWSER_ENGINE, appBaseUrl, previewBaseUrl);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
    }

    private void runLoop() {
        log.info("管理员预览机器人等待新反馈");
        while (running) {
            String id;
            try {
                id = submissions.takeNextId();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (id == null) {
                continue;
            }
            try {
                process(id);
            } catch (Throwable t) {
                log.warn("管理员预览任务异常 id={}：{}", shortId(id), safeMessage(t));
                submissions.markFailed(id, "管理员预览暂不可用");
            }
        }
        log.info("管理员预览机器人已停止");
    }

    private void process(String id) {
        Submission submission = submissions.find(id);
        if (submission == null) {
            return;
        }
        submissions.markProcessing(id);
        log.info("管理员预览任务开始 id={}，正在启动隔离浏览器", shortId(id));

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (!running) {
                submissions.markFailed(id, "服务正在关闭");
                return;
            }
            try {
                runBrowser(id, submission.getPreviewToken());
                if (submissions.isCompleted(id)) {
                    log.info("管理员预览任务完成 id={}：管理员浏览器已触发状态变更", shortId(id));
                    return;
                }
                if (submissions.isFailed(id)) {
                    return;
                }
                submissions.markViewed(id);
                log.info("管理员预览任务完成 id={}：页面已查看，未触发状态变更", shortId(id));
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                submissions.markFailed(id, "服务正在关闭");
                return;
            } catch (Exception e) {
                if (submissions.isCompleted(id)) {
                    log.info("管理员预览任务完成 id={}：管理员浏览器已触发状态变更", shortId(id));
                    return;
                }
                log.warn("管理员预览第 {}/{} 次尝试失败 id={}：{}",
                        attempt, MAX_ATTEMPTS, shortId(id), safeMessage(e));
                if (attempt >= MAX_ATTEMPTS) {
                    submissions.markFailed(id, "管理员预览暂不可用");
                    log.warn("管理员预览任务失败 id={}，已放弃", shortId(id));
                    return;
                }
            }
        }
    }

    /**
     * 在独立 WebClient 中完成真实浏览器会话。任何异常都会传播给上层以决定重试或失败；
     * finally 中尽力注销管理员会话，避免无意义地保留 HttpSession。
     */
    private void runBrowser(String id, String previewToken) throws Exception {
        try (WebClient client = new WebClient(BrowserVersion.CHROME)) {
            configure(client);
            try {
                HtmlPage loginPage = client.getPage(appBaseUrl + "/admin/login");
                int loginStatus = loginPage.getWebResponse().getStatusCode();
                if (loginStatus != 200) {
                    throw new IllegalStateException("管理员登录页不可用（HTTP " + loginStatus + "）");
                }
                HtmlForm form = loginPage.getForms().get(0);
                HtmlInput password = form.getInputByName("password");
                password.setValue(credentials.passwordForBrowser());
                HtmlButton loginButton = form.getButtonByName("login");
                // 浏览器内提交登录表单：JSESSIONID 由 CookieManager 接收并保存
                loginButton.click();

                Page context = client.getPage(appBaseUrl + "/admin/preview-context/" + id);
                int contextStatus = context.getWebResponse().getStatusCode();
                if (contextStatus != 200) {
                    throw new IllegalStateException("管理员预览上下文建立失败（HTTP " + contextStatus + "）");
                }

                // 跨端口加载用户提交的 HTML：127.0.0.1:18081 与 127.0.0.1:8080 同主机不同端口
                Page preview = client.getPage(previewBaseUrl + "/preview/" + id + "/" + previewToken);
                int previewStatus = preview.getWebResponse().getStatusCode();
                if (previewStatus != 200) {
                    throw new IllegalStateException("反馈预览页面加载失败（HTTP " + previewStatus + "）");
                }

                // 浏览器执行页面内的 JS / 自动提交；等待目标请求被服务端处理完成
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_FOR_TRIGGER_MS);
                while (running && !submissions.isTerminal(id) && System.nanoTime() < deadline) {
                    client.waitForBackgroundJavaScript(200);
                    Thread.sleep(40);
                }
                client.waitForBackgroundJavaScript(200);
                Thread.sleep(120);
            } finally {
                try {
                    client.getPage(appBaseUrl + "/admin/logout");
                } catch (Exception ignored) {
                    // 注销失败不影响已记录的回执；会话会在超时后失效
                }
            }
        }
    }

    private void configure(WebClient client) {
        WebClientOptions options = client.getOptions();
        options.setJavaScriptEnabled(true);
        options.setCssEnabled(false);
        options.setDownloadImages(false);
        options.setThrowExceptionOnScriptError(false);
        options.setThrowExceptionOnFailingStatusCode(false);
        options.setRedirectEnabled(true);
        options.setTimeout(8_000);
        options.setPopupBlockerEnabled(true);
        options.setGeolocationEnabled(false);

        // 攻击页面可能包含 alert/confirm/prompt 或 beforeunload；静默处理，避免中断预览流程
        client.setAlertHandler((page, message) -> { });
        client.setConfirmHandler((page, message) -> true);
        client.setPromptHandler((page, message, defaultValue) -> defaultValue != null ? defaultValue : "");
        client.setOnbeforeunloadHandler((page, message) -> true);
        client.setStatusHandler((page, message) -> { });
        client.setIncorrectnessListener((message, origin) -> { });
        client.setCssErrorHandler(new SilentCssErrorHandler());

        // 真实浏览器 UA 中带 CNS-AdminPreview，服务端回执可据此证明请求来自管理员预览浏览器
        client.addRequestHeader("User-Agent", USER_AGENT);

        // 出网沙箱：只允许访问应用端口与内部预览端口（均为容器 127.0.0.1 回环）
        client.setWebConnection(new LoopbackOnlyWebConnection(
                new HttpWebConnection(client), Set.of(appPort, previewPort)));
    }

    private static String stripTrailingSlash(String value) {
        String result = value == null ? "" : value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String shortId(String id) {
        return id == null ? "-" : id.substring(0, Math.min(8, id.length()));
    }

    private static String safeMessage(Throwable throwable) {
        String name = throwable.getClass().getSimpleName();
        String message = throwable.getMessage();
        if (message == null || message.isBlank()) {
            return name;
        }
        String trimmed = message.length() > 180 ? message.substring(0, 180) + "…" : message;
        return name + ": " + trimmed;
    }
}
