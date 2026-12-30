package com.cns.gateway.security;

import com.cns.gateway.config.AuthProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class JwtAuthFilter implements GlobalFilter, Ordered {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USERNAME_HEADER = "X-Username";
    public static final String USER_ROLE_HEADER = "X-User-Role";

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final AuthProperties authProperties;
    private final ObjectMapper objectMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public JwtAuthFilter(JwtService jwtService, AuthProperties authProperties, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.authProperties = authProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        if (path.equals("/internal") || path.startsWith("/internal/")) {
            return writeError(exchange, HttpStatus.NOT_FOUND, 404, "not found");
        }
        if (!authProperties.isEnabled()
                || HttpMethod.OPTIONS.equals(request.getMethod())
                || !isProtected(path)
                || isWhitelisted(path)) {
            return chain.filter(exchange);
        }

        String token = extractToken(request, path);
        if (token == null || token.isBlank()) {
            return writeUnauthorized(exchange);
        }

        Claims claims = jwtService.parse(token);
        if (claims == null) {
            return writeUnauthorized(exchange);
        }

        Object userId = claims.get("uid");
        String username = claims.getSubject();
        String role = claims.get("role", String.class);

        ServerHttpRequest mutated = request.mutate()
                .headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USERNAME_HEADER);
                    headers.remove(USER_ROLE_HEADER);
                    if (userId != null) {
                        headers.set(USER_ID_HEADER, String.valueOf(userId));
                    }
                    if (username != null) {
                        headers.set(USERNAME_HEADER, username);
                    }
                    if (role != null) {
                        headers.set(USER_ROLE_HEADER, role);
                    }
                })
                .build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private String extractToken(ServerHttpRequest request, String path) {
        // /instance/** 是代理到靶场容器的流量：浏览器由 FD_SESSION Cookie 证明平台身份，
        // 而 Authorization 头属于靶场应用自己的令牌（如 JWT 场景的 lumen_token），不能拿来当平台 JWT 校验。
        if (path.startsWith("/instance/")) {
            org.springframework.http.HttpCookie cookie = request.getCookies().getFirst("FD_SESSION");
            if (cookie != null) {
                return cookie.getValue();
            }
        }
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(BEARER_PREFIX)) {
            return authorization.substring(BEARER_PREFIX.length());
        }
        return null;
    }

    private boolean isProtected(String path) {
        return authProperties.getProtectedPaths().stream()
                .anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private boolean isWhitelisted(String path) {
        return authProperties.getWhitelist().stream()
                .anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private Mono<Void> writeUnauthorized(ServerWebExchange exchange) {
        return writeError(exchange, HttpStatus.UNAUTHORIZED, 401, "unauthorized");
    }

    private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, int code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", null);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException ex) {
            bytes = ("{\"code\":" + code + ",\"message\":\"" + message + "\",\"data\":null}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
