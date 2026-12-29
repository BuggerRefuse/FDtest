package com.cnsrange.ssrf.service;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 链接预览核心逻辑。
 *
 * 教学说明（故意保留的漏洞）：服务端使用系统 curl 以参数列表方式抓取用户提供的 URL，
 * 不经过 shell，也不校验主机、端口或协议（仅用 curl 的 --proto 排除 file 避免读取本地文件）。
 * 参数列表调用避免了命令注入，但用户可以让服务端访问任意内网地址（SSRF）。
 * 这里允许 http/https/gopher/gophers/ftp/ftps/dict/telnet，其中 gopher 正是读取内网 Redis 的入口。
 */
@Service
public class PreviewService {

    private static final int MAX_OUTPUT_BYTES = 256 * 1024;
    private static final int MAX_CONTENT_CHARS = 6000;
    private static final int MAX_TITLE_CHARS = 160;
    private static final int CURL_MAX_TIME_SECONDS = 8;
    private static final int HARD_TIMEOUT_SECONDS = 12;
    private static final String META_MARKER = "__CURL_PREVIEW_META__";
    /** 仅排除 file；其余协议不限制，且不做任何主机/端口校验（漏洞点）。 */
    private static final String ALLOWED_PROTOCOLS = "=http,https,gopher,gophers,ftp,ftps,dict,telnet";

    private static final Pattern TITLE_PATTERN = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern SCRIPT_STYLE_PATTERN =
            Pattern.compile("(?is)<(script|style|noscript)[^>]*>.*?</\\1>");
    private static final Pattern COMMENT_PATTERN = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern HEAD_PATTERN = Pattern.compile("(?is)<head[^>]*>.*?</head>");
    private static final Pattern BODY_PATTERN = Pattern.compile("(?is)<body[^>]*>(.*?)</body>");
    private static final Pattern TAG_PATTERN = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    public Map<String, Object> preview(String url) {
        long startedAt = System.currentTimeMillis();
        Map<String, Object> result = baseResult(url);
        Process process = null;
        try {
            List<String> command = List.of(
                    "curl",
                    "-sS",
                    "--globoff",
                    "--max-time", String.valueOf(CURL_MAX_TIME_SECONDS),
                    "--connect-timeout", "4",
                    "--max-filesize", "262144",
                    "--max-redirs", "3",
                    "-L",
                    "--proto", ALLOWED_PROTOCOLS,
                    "-w", "\n" + META_MARKER + "%{http_code}|%{content_type}|%{url_effective}",
                    "--",
                    url
            );
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            process.getOutputStream().close();

            final Process runningProcess = process;
            final ByteArrayOutputStream captured = new ByteArrayOutputStream();
            final int[] capturedSize = {0};
            Thread reader = new Thread(() -> {
                try (InputStream in = runningProcess.getInputStream()) {
                    byte[] chunk = new byte[8192];
                    int read;
                    while ((read = in.read(chunk)) != -1) {
                        if (capturedSize[0] >= MAX_OUTPUT_BYTES) {
                            continue;
                        }
                        int allowed = Math.min(read, MAX_OUTPUT_BYTES - capturedSize[0]);
                        synchronized (captured) {
                            captured.write(chunk, 0, allowed);
                        }
                        capturedSize[0] += allowed;
                    }
                } catch (IOException ignored) {
                    // 进程被终止或读取中断：以已捕获的输出为准
                }
            }, "preview-curl-reader");
            reader.setDaemon(true);
            reader.start();

            boolean finished = process.waitFor(HARD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            reader.join(1500);
            byte[] rawOutput;
            synchronized (captured) {
                rawOutput = captured.toByteArray();
            }
            String output = new String(rawOutput, StandardCharsets.UTF_8);

            if (!finished) {
                return failure(result, "获取超时，请确认链接可访问后重试", startedAt);
            }
            int exitCode = process.exitValue();

            String body = output;
            String meta = "";
            int markerIndex = output.lastIndexOf("\n" + META_MARKER);
            if (markerIndex >= 0) {
                body = output.substring(0, markerIndex);
                meta = output.substring(markerIndex + 1 + META_MARKER.length());
                int lineEnd = meta.indexOf('\n');
                if (lineEnd >= 0) {
                    meta = meta.substring(0, lineEnd);
                }
            }
            if (exitCode != 0) {
                String detail = body.trim();
                if (detail.length() > 300) {
                    detail = detail.substring(0, 300);
                }
                String message = detail.isEmpty() ? "无法获取该链接的内容" : "无法获取该链接的内容：" + detail;
                return failure(result, message, startedAt);
            }

            String[] metaParts = meta.split("\\|", -1);
            int httpStatus = 0;
            if (metaParts.length > 0) {
                try {
                    httpStatus = Integer.parseInt(metaParts[0].trim());
                } catch (NumberFormatException ignored) {
                    // gopher/ftp 等非 HTTP 响应没有状态码
                }
            }
            String contentType = metaParts.length > 1 ? metaParts[1].trim() : "";
            String effectiveUrl = metaParts.length > 2 && !metaParts[2].isBlank()
                    ? metaParts[2].trim() : url;

            boolean html = contentType.toLowerCase().contains("text/html")
                    || body.stripLeading().toLowerCase().startsWith("<!doctype html")
                    || body.stripLeading().toLowerCase().startsWith("<html");
            String title;
            String content;
            if (html) {
                title = extractTitle(body);
                content = extractVisibleText(body);
            } else {
                title = hostTitle(effectiveUrl);
                content = limit(body.replace("\r\n", "\n").replace('\r', '\n'), MAX_CONTENT_CHARS);
            }
            if (title.isBlank()) {
                title = hostTitle(effectiveUrl);
            }

            result.put("success", true);
            result.put("status", httpStatus >= 100 ? "HTTP " + httpStatus : "已获取");
            result.put("httpStatus", httpStatus);
            result.put("title", title);
            result.put("content", content);
            result.put("contentType", contentType);
            result.put("effectiveUrl", effectiveUrl);
            result.put("bytes", body.getBytes(StandardCharsets.UTF_8).length);
            result.put("elapsedMs", System.currentTimeMillis() - startedAt);
            return result;
        } catch (Exception e) {
            return failure(result, "预览服务暂时不可用，请稍后重试", startedAt);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private Map<String, Object> baseResult(String url) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("url", url);
        result.put("status", "获取失败");
        result.put("httpStatus", 0);
        result.put("title", "链接预览");
        result.put("content", "");
        result.put("contentType", "");
        result.put("effectiveUrl", url);
        result.put("bytes", 0);
        result.put("elapsedMs", 0);
        return result;
    }

    private Map<String, Object> failure(Map<String, Object> result, String message, long startedAt) {
        result.put("success", false);
        result.put("status", "获取失败");
        result.put("httpStatus", 0);
        result.put("title", "链接预览");
        result.put("content", "");
        result.put("bytes", 0);
        result.put("error", message);
        result.put("elapsedMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    private String extractTitle(String html) {
        Matcher matcher = TITLE_PATTERN.matcher(html);
        if (!matcher.find()) {
            return "";
        }
        String title = WHITESPACE_PATTERN.matcher(matcher.group(1)).replaceAll(" ").trim();
        return limit(HtmlUtils.htmlUnescape(title), MAX_TITLE_CHARS);
    }

    private String extractVisibleText(String html) {
        String body = html;
        Matcher bodyMatcher = BODY_PATTERN.matcher(html);
        if (bodyMatcher.find()) {
            body = bodyMatcher.group(1);
        }
        body = SCRIPT_STYLE_PATTERN.matcher(body).replaceAll(" ");
        body = COMMENT_PATTERN.matcher(body).replaceAll(" ");
        body = HEAD_PATTERN.matcher(body).replaceAll(" ");
        body = TAG_PATTERN.matcher(body).replaceAll(" ");
        body = HtmlUtils.htmlUnescape(body);
        body = WHITESPACE_PATTERN.matcher(body).replaceAll(" ").trim();
        return limit(body, MAX_CONTENT_CHARS);
    }

    private String hostTitle(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return "链接内容";
            }
            int port = uri.getPort();
            return port > 0 ? host + ":" + port : host;
        } catch (Exception e) {
            return "链接内容";
        }
    }

    private String limit(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars) + "…";
    }
}
