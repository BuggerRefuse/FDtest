package com.fdtest.scheduler.proxy;

import com.fdtest.scheduler.auth.Actor;
import com.fdtest.scheduler.auth.ActorResolver;
import com.fdtest.scheduler.config.SchedulerProperties;
import com.fdtest.scheduler.instance.InstanceRecord;
import com.fdtest.scheduler.instance.InstanceService;
import com.fdtest.scheduler.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
public class InstanceProxyController {

    private static final Set<String> HOP_BY_HOP_REQUEST_HEADERS = Set.of(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade", "host", "content-length",
            "expect", "accept-encoding", "authorization", "origin", "referer",
            "x-user-id", "x-username", "x-user-role");
    private static final Set<String> HOP_BY_HOP_RESPONSE_HEADERS = Set.of(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade", "content-length", "content-encoding");

    private final InstanceService instanceService;
    private final ActorResolver actorResolver;
    private final ProxyResponseRewriter rewriter;
    private final SchedulerProperties properties;
    private final HttpClient httpClient;

    public InstanceProxyController(InstanceService instanceService, ActorResolver actorResolver,
                                   ProxyResponseRewriter rewriter, SchedulerProperties properties) {
        this.instanceService = instanceService;
        this.actorResolver = actorResolver;
        this.rewriter = rewriter;
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getProxyConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    @GetMapping("/instance/{instanceId}")
    public ResponseEntity<Void> redirectRoot(@PathVariable String instanceId, HttpServletRequest request) {
        Actor actor = actorResolver.resolve(request);
        instanceService.requireProxyTarget(actor, instanceId);
        String location = rewriter.prefix(instanceId) + "/";
        String query = request.getQueryString();
        if (query != null && !query.isBlank()) {
            location = location + "?" + query;
        }
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, location).build();
    }

    @RequestMapping("/instance/{instanceId}/**")
    public ResponseEntity<byte[]> proxy(@PathVariable String instanceId, HttpServletRequest request) {
        Actor actor = actorResolver.resolve(request);
        InstanceRecord record = instanceService.requireProxyTarget(actor, instanceId);
        String prefix = rewriter.prefix(instanceId);

        String rawUri = request.getRequestURI();
        String instancePath = "/instance/" + instanceId;
        String upstreamPath = rawUri.length() > instancePath.length()
                ? rawUri.substring(instancePath.length())
                : "/";
        if (upstreamPath.isEmpty()) {
            upstreamPath = "/";
        }
        String query = request.getQueryString();
        String pathAndQuery = query == null || query.isEmpty() ? upstreamPath : upstreamPath + "?" + query;

        URI targetUri;
        try {
            targetUri = URI.create("http://" + properties.getProxyHost() + ":" + record.getHostPort() + pathAndQuery);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(400, "invalid request path");
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(targetUri)
                .timeout(Duration.ofMillis(properties.getProxyReadTimeoutMs()));

        Map<String, List<String>> inboundHeaders = extractRequestHeaders(request);
        for (Map.Entry<String, List<String>> entry : inboundHeaders.entrySet()) {
            String name = entry.getKey();
            String lower = name.toLowerCase(Locale.ROOT);
            if (HOP_BY_HOP_REQUEST_HEADERS.contains(lower)) {
                continue;
            }
            if ("cookie".equals(lower)) {
                String filtered = rewriter.filterRequestCookie(String.join("; ", entry.getValue()));
                if (filtered != null) {
                    builder.header(HttpHeaders.COOKIE, filtered);
                }
                continue;
            }
            for (String value : entry.getValue()) {
                builder.header(name, value);
            }
        }
        builder.header("Accept-Encoding", "identity");

        String method = request.getMethod().toUpperCase(Locale.ROOT);
        try {
            HttpRequest.BodyPublisher publisher = hasRequestBody(method)
                    ? HttpRequest.BodyPublishers.ofByteArray(request.getInputStream().readAllBytes())
                    : HttpRequest.BodyPublishers.noBody();
            builder.method(method, publisher);
            HttpResponse<byte[]> upstream = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            return buildResponse(upstream, prefix);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(502, "instance unavailable");
        } catch (IOException ex) {
            throw new ApiException(502, "instance unavailable");
        }
    }

    private ResponseEntity<byte[]> buildResponse(HttpResponse<byte[]> upstream, String prefix) {
        byte[] body = upstream.body() == null ? new byte[0] : upstream.body();
        String contentType = upstream.headers().firstValue("content-type").orElse(null);
        if (rewriter.shouldRewriteBody(contentType) && body.length > 0) {
            String text = new String(body, StandardCharsets.UTF_8);
            body = rewriter.rewriteBody(text, prefix).getBytes(StandardCharsets.UTF_8);
        }

        HttpHeaders headers = new HttpHeaders();
        for (Map.Entry<String, List<String>> entry : upstream.headers().map().entrySet()) {
            String name = entry.getKey();
            String lower = name.toLowerCase(Locale.ROOT);
            if (HOP_BY_HOP_RESPONSE_HEADERS.contains(lower)) {
                continue;
            }
            if ("set-cookie".equals(lower)) {
                for (String cookie : entry.getValue()) {
                    headers.add(HttpHeaders.SET_COOKIE, rewriter.rewriteSetCookie(cookie, prefix));
                }
                continue;
            }
            if ("location".equals(lower)) {
                for (String location : entry.getValue()) {
                    headers.add(HttpHeaders.LOCATION, rewriter.rewriteLocation(location, prefix));
                }
                continue;
            }
            for (String value : entry.getValue()) {
                headers.add(name, value);
            }
        }

        HttpStatus status = HttpStatus.resolve(upstream.statusCode());
        int statusCode = status == null ? HttpStatus.BAD_GATEWAY.value() : status.value();
        if (statusCode != HttpStatus.NO_CONTENT.value() && statusCode != HttpStatus.NOT_MODIFIED.value()) {
            headers.setContentLength(body.length);
        }
        return ResponseEntity.status(statusCode)
                .headers(headers)
                .body(body);
    }

    private Map<String, List<String>> extractRequestHeaders(HttpServletRequest request) {
        Map<String, List<String>> headers = new java.util.LinkedHashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name, Collections.list(request.getHeaders(name)));
        }
        return headers;
    }

    private boolean hasRequestBody(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)
                || "DELETE".equals(method);
    }
}