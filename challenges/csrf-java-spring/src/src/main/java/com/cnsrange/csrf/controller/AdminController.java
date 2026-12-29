package com.cnsrange.csrf.controller;

import com.cnsrange.csrf.model.DeliveryRecord;
import com.cnsrange.csrf.model.Submission;
import com.cnsrange.csrf.service.AdminCredentialService;
import com.cnsrange.csrf.service.SettingsService;
import com.cnsrange.csrf.service.SubmissionService;
import com.cnsrange.csrf.web.RequestGuards;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员登录、预览上下文与公告设置。
 *
 * <p>【故意保留的漏洞】{@code /api/admin/settings/publish} 与
 * {@code /api/admin/settings/private} 只检查管理员会话，不校验 CSRF token，
 * 也不限制请求来源/Referer，并且允许 GET 触发状态变更。管理员预览机器人会在
 * 127.0.0.1:18081 的隔离预览页中执行用户提交的 HTML；该页面与 127.0.0.1:8080
 * 端口不同但主机相同，Cookie 会随顶层导航自动发送。</p>
 *
 * <p>管理员登录入口只允许容器回环地址访问，随机口令只由应用内机器人使用。</p>
 */
@Controller
public class AdminController {

    static final String ADMIN_AUTHENTICATED = "cns.csrf.admin.authenticated";
    static final String PREVIEW_CONTEXT_ID = "cns.csrf.admin.previewContextId";

    private static final MediaType HTML_UTF8 = MediaType.parseMediaType("text/html;charset=UTF-8");
    private static final String LOGIN_PAGE = """
            <!doctype html>
            <html lang="zh-CN">
            <head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>内部预览登录</title>
            <style>
              body{margin:0;font:14px/1.6 -apple-system,BlinkMacSystemFont,"Segoe UI","Microsoft YaHei",sans-serif;background:#f4f6f9;color:#1f2937}
              .wrap{width:min(380px,calc(100% - 32px));margin:80px auto;background:#fff;border:1px solid #e5e7eb;border-radius:14px;padding:28px;box-shadow:0 8px 24px rgba(15,23,42,.06)}
              h1{font-size:20px;margin:0 0 6px}p{color:#6b7280;margin:0 0 20px}
              label{display:block;font-weight:600;margin-bottom:6px}
              input{width:100%;box-sizing:border-box;border:1px solid #d1d5db;border-radius:8px;padding:10px 12px;font-size:14px}
              button{margin-top:16px;width:100%;border:0;border-radius:8px;padding:11px 16px;background:#2563eb;color:#fff;font-size:14px;font-weight:600;cursor:pointer}
            </style></head>
            <body><main class="wrap"><h1>内部预览登录</h1><p>仅内容审核工作台使用。</p>
            <form method="post" action="/admin/login">
              <label for="password">管理口令</label>
              <input id="password" name="password" type="password" autocomplete="off" required>
              <button type="submit" name="login" value="1">进入工作台</button>
            </form></main></body></html>
            """;

    private final AdminCredentialService credentials;
    private final SubmissionService submissions;
    private final SettingsService settings;

    public AdminController(AdminCredentialService credentials,
                           SubmissionService submissions,
                           SettingsService settings) {
        this.credentials = credentials;
        this.submissions = submissions;
        this.settings = settings;
    }

    @GetMapping(value = "/admin/login", produces = "text/html")
    @ResponseBody
    public ResponseEntity<String> loginPage(HttpServletRequest request) {
        if (!RequestGuards.isLoopback(request)) {
            return html(HttpStatus.FORBIDDEN, "<!doctype html><meta charset=\"utf-8\"><title>Forbidden</title>不允许访问");
        }
        return html(HttpStatus.OK, LOGIN_PAGE);
    }

    @PostMapping(value = "/admin/login", produces = "text/html")
    @ResponseBody
    public ResponseEntity<String> login(@RequestParam(name = "password", defaultValue = "") String password,
                                        HttpServletRequest request) {
        if (!RequestGuards.isLoopback(request)) {
            return html(HttpStatus.FORBIDDEN, "<!doctype html><meta charset=\"utf-8\"><title>Forbidden</title>不允许访问");
        }
        if (!credentials.matches(password)) {
            return html(HttpStatus.UNAUTHORIZED, LOGIN_PAGE.replace("<p>仅内容审核工作台使用。</p>",
                    "<p>管理口令不正确，请重试。</p>"));
        }
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute(ADMIN_AUTHENTICATED, Boolean.TRUE);
        session.removeAttribute(PREVIEW_CONTEXT_ID);
        return html(HttpStatus.OK,
                "<!doctype html><meta charset=\"utf-8\"><title>工作台</title>管理员会话已建立，可关闭此页。");
    }

    @RequestMapping(value = "/admin/logout", method = {RequestMethod.GET, RequestMethod.POST})
    @ResponseBody
    public ResponseEntity<String> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return html(HttpStatus.OK, "已退出管理员会话。");
    }

    @GetMapping("/admin/preview-context/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> previewContext(@PathVariable String id,
                                                              HttpServletRequest request) {
        if (!RequestGuards.isLoopback(request)) {
            return noStore(HttpStatus.FORBIDDEN, Map.of("ok", false, "error", "仅允许内部预览"));
        }
        if (!isAdmin(request)) {
            return noStore(HttpStatus.UNAUTHORIZED, Map.of("ok", false, "error", "需要管理员会话"));
        }
        if (submissions.find(id) == null) {
            return noStore(HttpStatus.NOT_FOUND, Map.of("ok", false, "error", "预览记录不存在"));
        }
        request.getSession(false).setAttribute(PREVIEW_CONTEXT_ID, id);
        return noStore(HttpStatus.OK, Map.of("ok", true));
    }

    /**
     * 故意缺少 CSRF 防护的状态变更接口。浏览器顶层 GET 会自动携带 SameSite=Lax
     * 的管理员会话 Cookie；来源页面可以是 127.0.0.1:18081 上的不可信预览 HTML。
     */
    @RequestMapping(value = {"/api/admin/settings/publish", "/api/admin/settings/private"},
            method = {RequestMethod.GET, RequestMethod.POST})
    @ResponseBody
    public ResponseEntity<Map<String, Object>> changeSettings(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || !Boolean.TRUE.equals(session.getAttribute(ADMIN_AUTHENTICATED))) {
            return noStore(HttpStatus.UNAUTHORIZED, Map.of("ok", false, "error", "需要管理员会话"));
        }

        boolean publish = request.getRequestURI().endsWith("/publish");
        boolean before = settings.setPublicFlag(publish);
        boolean changed = before != publish;

        Object contextId = session.getAttribute(PREVIEW_CONTEXT_ID);
        boolean deliveryRecorded = false;
        if (contextId instanceof String id && submissions.find(id) != null) {
            DeliveryRecord delivery = new DeliveryRecord(
                    "HtmlUnit 4.20.0",
                    request.getMethod(),
                    request.getRequestURI(),
                    RequestGuards.carriesSessionCookie(request),
                    true,
                    request.getHeader("Referer"),
                    request.getHeader("User-Agent"),
                    changed,
                    publish,
                    Instant.now());
            submissions.recordDelivery(id, delivery);
            deliveryRecorded = true;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("published", publish);
        body.put("changed", changed);
        body.put("deliveryRecorded", deliveryRecorded);
        return noStore(HttpStatus.OK, body);
    }

    private boolean isAdmin(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null
                && Boolean.TRUE.equals(session.getAttribute(ADMIN_AUTHENTICATED));
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .contentType(HTML_UTF8)
                .body(body);
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
