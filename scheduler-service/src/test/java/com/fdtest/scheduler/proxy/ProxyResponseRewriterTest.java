package com.fdtest.scheduler.proxy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyResponseRewriterTest {

    private final ProxyResponseRewriter rewriter = new ProxyResponseRewriter();
    private final String prefix = "/instance/inst-abc";

    @Test
    void rewritesAbsolutePathsInHtml() {
        String html = "<a href=\"/\">home</a>"
                + "<script src=\"/static/app.js\"></script>"
                + "<form action=\"/login\" method=\"post\">"
                + "<link href=\"https://example.com/a.css\">"
                + "<script src=\"//cdn.example.com/a.js\"></script>";
        String rewritten = rewriter.rewriteBody(html, prefix);
        assertTrue(rewritten.contains("href=\"/instance/inst-abc/\""));
        assertTrue(rewritten.contains("src=\"/instance/inst-abc/static/app.js\""));
        assertTrue(rewritten.contains("action=\"/instance/inst-abc/login\""));
        assertTrue(rewritten.contains("href=\"https://example.com/a.css\""));
        assertTrue(rewritten.contains("src=\"//cdn.example.com/a.js\""));
    }

    @Test
    void rewritesQuotedFetchAndCssUrls() {
        String script = "fetch('/api/me'); var x = \"/?error=login_required\";";
        assertEquals("fetch('/instance/inst-abc/api/me'); var x = \"/instance/inst-abc/?error=login_required\";",
                rewriter.rewriteBody(script, prefix));

        String css = "body { background: url(/static/bg.png); }";
        assertEquals("body { background: url(/instance/inst-abc/static/bg.png); }",
                rewriter.rewriteBody(css, prefix));
    }

    @Test
    void rewritesLocationAndSetCookie() {
        assertEquals("/instance/inst-abc/login?x=1", rewriter.rewriteLocation("/login?x=1", prefix));
        assertEquals("/instance/inst-abc/foo",
                rewriter.rewriteLocation("http://127.0.0.1:8080/foo", prefix));
        assertEquals("https://example.com/foo",
                rewriter.rewriteLocation("https://example.com/foo", prefix));
        assertEquals("sid=abc; Path=/instance/inst-abc/; HttpOnly",
                rewriter.rewriteSetCookie("sid=abc; Path=/; HttpOnly", prefix));
    }

    @Test
    void filtersPlatformCookieAndDetectsTextContentTypes() {
        assertEquals("sid=abc; theme=dark",
                rewriter.filterRequestCookie("FD_SESSION=token; sid=abc; theme=dark"));
        assertNull(rewriter.filterRequestCookie("FD_SESSION=token"));
        assertTrue(rewriter.shouldRewriteBody("text/html; charset=UTF-8"));
        assertTrue(rewriter.shouldRewriteBody("application/javascript"));
        assertFalse(rewriter.shouldRewriteBody("application/json"));
        assertFalse(rewriter.shouldRewriteBody("image/png"));
    }
}