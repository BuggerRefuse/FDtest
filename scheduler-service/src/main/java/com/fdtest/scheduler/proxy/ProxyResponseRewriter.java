package com.fdtest.scheduler.proxy;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ProxyResponseRewriter {

    private static final Pattern QUOTED_ABSOLUTE_PATH = Pattern.compile("([\"'`])/(?!/|instance/)");
    private static final Pattern CSS_ABSOLUTE_URL = Pattern.compile("url\\(\\s*/(?!/|instance/)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COOKIE_PATH = Pattern.compile("(?i)(;\\s*path=)/(?!/|instance/)");
    private static final Pattern LOCAL_ABSOLUTE_LOCATION = Pattern.compile(
            "^https?://(?:localhost|127\\.0\\.0\\.1)(?::\\d+)?(/.*)?$", Pattern.CASE_INSENSITIVE);

    public String prefix(String instanceId) {
        return "/instance/" + instanceId;
    }

    public boolean shouldRewriteBody(String contentType) {
        if (contentType == null) {
            return false;
        }
        String normalized = contentType.toLowerCase(Locale.ROOT);
        return normalized.contains("text/html")
                || normalized.contains("text/css")
                || normalized.contains("javascript")
                || normalized.contains("ecmascript")
                || normalized.contains("image/svg+xml");
    }

    public String rewriteBody(String body, String prefix) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        String result = replaceQuotedPaths(body, prefix);
        result = replaceCssUrls(result, prefix);
        return result;
    }

    public String rewriteLocation(String location, String prefix) {
        if (location == null || location.isBlank()) {
            return location;
        }
        if (location.startsWith("/") && !location.startsWith("//") && !location.startsWith(prefix + "/")) {
            return prefix + location;
        }
        Matcher matcher = LOCAL_ABSOLUTE_LOCATION.matcher(location);
        if (matcher.matches()) {
            String path = matcher.group(1);
            if (path == null || path.isEmpty()) {
                return prefix + "/";
            }
            if (path.startsWith(prefix + "/")) {
                return path;
            }
            return prefix + path;
        }
        return location;
    }

    public String rewriteSetCookie(String cookie, String prefix) {
        if (cookie == null || cookie.isBlank()) {
            return cookie;
        }
        Matcher matcher = COOKIE_PATH.matcher(cookie);
        if (!matcher.find()) {
            return cookie;
        }
        return matcher.replaceAll("$1" + Matcher.quoteReplacement(prefix + "/"));
    }

    public String filterRequestCookie(String cookie) {
        if (cookie == null || cookie.isBlank()) {
            return null;
        }
        List<String> kept = new ArrayList<>();
        for (String part : cookie.split(";")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int separator = trimmed.indexOf('=');
            String name = separator >= 0 ? trimmed.substring(0, separator).trim() : trimmed;
            if ("FD_SESSION".equals(name)) {
                continue;
            }
            kept.add(trimmed);
        }
        return kept.isEmpty() ? null : String.join("; ", kept);
    }

    private String replaceQuotedPaths(String input, String prefix) {
        Matcher matcher = QUOTED_ABSOLUTE_PATH.matcher(input);
        return matcher.replaceAll("$1" + Matcher.quoteReplacement(prefix + "/"));
    }

    private String replaceCssUrls(String input, String prefix) {
        Matcher matcher = CSS_ABSOLUTE_URL.matcher(input);
        return matcher.replaceAll(Matcher.quoteReplacement("url(" + prefix + "/"));
    }
}