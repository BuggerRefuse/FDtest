package com.cnsrange.jwt.config;

import com.cnsrange.jwt.service.JwtService;
import com.cnsrange.jwt.service.JwtService.InvalidTokenException;
import com.cnsrange.jwt.service.JwtService.TokenClaims;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 对 {@code /api/**}（除登录接口）做 Bearer 令牌校验，通过后把身份声明放进请求属性。
 *
 * <p>校验逻辑全部委托给 {@link JwtService#parse(String)}；过滤器本身只负责取令牌、
 * 调用解析、写入属性与返回 401，不额外检查令牌来源。</p>
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    public static final String ATTR_SUBJECT = "auth.subject";
    public static final String ATTR_ROLE = "auth.role";
    public static final String ATTR_UID = "auth.uid";

    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtService jwtService, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || "/api/auth/login".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            writeUnauthorized(response);
            return;
        }
        String token = header.substring("Bearer ".length()).trim();
        try {
            TokenClaims claims = jwtService.parse(token);
            request.setAttribute(ATTR_SUBJECT, claims.subject());
            request.setAttribute(ATTR_ROLE, claims.role());
            request.setAttribute(ATTR_UID, claims.uid());
            filterChain.doFilter(request, response);
        } catch (InvalidTokenException ex) {
            // 不把解析细节（alg、签名是否匹配、是否过期）返回给调用方。
            writeUnauthorized(response);
        }
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        objectMapper.writeValue(response.getWriter(), Map.of("error", "登录状态无效或已过期，请重新登录。"));
    }
}