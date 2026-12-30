package com.cns.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.cns.gateway.config.AuthProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class JwtAuthFilterTest {

    private static final String SECRET = "fdtest-dev-secret-key-please-change-in-production-2026";

    private JwtAuthFilter filter;
    private ServerWebExchange[] forwarded;
    private GatewayFilterChain chain;

    @BeforeEach
    void setUp() {
        AuthProperties properties = new AuthProperties();
        properties.setEnabled(true);
        properties.setWhitelist(List.of("/api/auth/login", "/api/auth/register", "/api/platform/status"));
        filter = new JwtAuthFilter(new JwtService(SECRET), properties, new ObjectMapper());
        forwarded = new ServerWebExchange[1];
        chain = exchange -> {
            forwarded[0] = exchange;
            return Mono.empty();
        };
    }

    @Test
    void rejectsMissingTokenWithUnifiedBody() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/api/auth/me").build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded[0]).isNull();
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body).contains("\"code\":401", "\"message\":\"unauthorized\"");
    }

    @Test
    void rejectsExpiredToken() {
        String token = token("admin", 1, "ADMIN", -60_000L);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded[0]).isNull();
    }

    @Test
    void allowsWhitelistedPathWithoutToken() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://gateway.test/api/auth/login").build());

        filter.filter(exchange, chain).block();

        assertThat(forwarded[0]).isNotNull();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void forwardsIdentityHeadersFromValidTokenAndOverwritesSpoofedHeaders() {
        String token = token("admin", 1, "ADMIN", 60_000L);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Username", "evil")
                        .header("X-User-Role", "SUPER_ADMIN")
                        .build());

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwarded[0].getRequest().getHeaders();
        assertThat(headers.getFirst(JwtAuthFilter.USER_ID_HEADER)).isEqualTo("1");
        assertThat(headers.getFirst(JwtAuthFilter.USERNAME_HEADER)).isEqualTo("admin");
        assertThat(headers.getFirst(JwtAuthFilter.USER_ROLE_HEADER)).isEqualTo("ADMIN");
    }

    @Test
    void allowsFrontendPageAndAssetsWithoutToken() {
        for (String path : List.of("/", "/login", "/assets/index-abc.js", "/favicon.ico")) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("http://gateway.test" + path).build());
            forwarded[0] = null;

            filter.filter(exchange, chain).block();

            assertThat(forwarded[0]).isNotNull();
            assertThat(exchange.getResponse().getStatusCode()).isNull();
        }
    }

    @Test
    void rejectsInternalBackendPathsAtGatewayEvenWithAdminToken() {
        String token = token("admin", 1, "ADMIN", 60_000L);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/internal/behavior-logs?userId=1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(forwarded[0]).isNull();
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body).contains("\"code\":404");
    }

    @Test
    void rejectsProtectedServicePathWithoutToken() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/agent/chat").build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded[0]).isNull();
    }

    @Test
    void rejectsInstanceProxyWithoutToken() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/instance/abc/").build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded[0]).isNull();
    }

    @Test
    void allowsInstanceProxyWithSessionCookieAndSetsIdentityHeaders() {
        String token = token("tester01", 2, "USER", 60_000L);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/instance/abc/")
                        .cookie(new HttpCookie("FD_SESSION", token))
                        .header("X-User-Id", "999")
                        .build());

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwarded[0].getRequest().getHeaders();
        assertThat(headers.getFirst(JwtAuthFilter.USER_ID_HEADER)).isEqualTo("2");
        assertThat(headers.getFirst(JwtAuthFilter.USERNAME_HEADER)).isEqualTo("tester01");
        assertThat(headers.getFirst(JwtAuthFilter.USER_ROLE_HEADER)).isEqualTo("USER");
    }

    private String token(String username, long uid, String role, long offsetMillis) {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Date now = new Date();
        return Jwts.builder()
                .subject(username)
                .claim("uid", uid)
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + offsetMillis))
                .signWith(key)
                .compact();
    }
}
