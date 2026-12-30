package com.cnsrange.jwt.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 极简 JWT 签发与校验（HS256）。
 *
 * <p>⚠ 故意保留的漏洞（A07:2025 / CWE-287）：{@link #parse(String)} 完全信任令牌头中的
 * {@code alg} 字段。当 {@code alg} 为 {@code none}（大小写不敏感）时，实现直接跳过签名校验
 * 并采信 payload 中的 {@code sub}/{@code role}/{@code uid} 声明——攻击者只需把自己合法
 * 令牌的 payload 改成管理员角色、把签名段留空，就能通过鉴权。这与历史上 jsonwebtoken
 * （CVE-2015-9235）等库的 “alg=none” 绕过属于同一类缺陷。</p>
 *
 * <p>正确做法见 README「修复对照」：服务端固定允许的算法白名单（且不允许 none）、
 * 用 {@link MessageDigest#isEqual} 校验 HMAC、校验 iss/aud/exp，角色从服务端数据源获取。</p>
 */
@Service
public class JwtService {

    /** 令牌校验通过后得到的身份声明。 */
    public record TokenClaims(String subject, String role, int uid, long exp) {}

    public static class InvalidTokenException extends RuntimeException {
        public InvalidTokenException(String message) {
            super(message);
        }
    }

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder B64_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DECODER = Base64.getUrlDecoder();

    private final ObjectMapper objectMapper;
    private final byte[] secret;
    private final long expirationSeconds;

    public JwtService(
            ObjectMapper objectMapper,
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-minutes:480}") long expirationMinutes) {
        this.objectMapper = objectMapper;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.expirationSeconds = expirationMinutes * 60;
    }

    /** 为合法登录的用户签发 HS256 令牌。 */
    public String issue(String subject, String role, int uid) {
        long now = Instant.now().getEpochSecond();
        ObjectNode header = objectMapper.createObjectNode();
        header.put("alg", "HS256");
        header.put("typ", "JWT");
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("sub", subject);
        payload.put("role", role);
        payload.put("uid", uid);
        payload.put("iat", now);
        payload.put("exp", now + expirationSeconds);
        try {
            String signingInput = encodeJson(header) + "." + encodeJson(payload);
            return signingInput + "." + B64_ENCODER.encodeToString(sign(signingInput));
        } catch (Exception ex) {
            throw new IllegalStateException("token issuance failed", ex);
        }
    }

    public long expirationSeconds() {
        return expirationSeconds;
    }

    /**
     * 解析并校验令牌，返回身份声明。
     *
     * @throws InvalidTokenException 令牌格式错误、算法不支持、签名不匹配或已过期
     */
    public TokenClaims parse(String token) {
        if (token == null || token.isBlank() || token.length() > 8192) {
            throw new InvalidTokenException("empty or oversized token");
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            throw new InvalidTokenException("malformed token");
        }
        try {
            JsonNode header = objectMapper.readTree(B64_DECODER.decode(parts[0]));
            String alg = header.path("alg").asText("");

            // ⚠ 故意漏洞：信任令牌头里的 alg。alg=none 时跳过签名校验，直接采信 payload 声明。
            if ("none".equalsIgnoreCase(alg)) {
                return toClaims(objectMapper.readTree(B64_DECODER.decode(parts[1])));
            }
            if (!"HS256".equals(alg)) {
                throw new InvalidTokenException("unsupported alg");
            }
            if (parts[2].isEmpty()) {
                throw new InvalidTokenException("missing signature");
            }
            byte[] expected = sign(parts[0] + "." + parts[1]);
            byte[] actual = B64_DECODER.decode(parts[2]);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new InvalidTokenException("signature mismatch");
            }
            return toClaims(objectMapper.readTree(B64_DECODER.decode(parts[1])));
        } catch (InvalidTokenException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidTokenException("unreadable token");
        }
    }

    private TokenClaims toClaims(JsonNode payload) {
        String subject = payload.path("sub").asText("");
        String role = payload.path("role").asText("");
        int uid = payload.path("uid").asInt(-1);
        long exp = payload.path("exp").asLong(0);
        if (subject.isBlank() || role.isBlank() || uid < 0 || subject.length() > 64 || role.length() > 32) {
            throw new InvalidTokenException("missing claims");
        }
        if (exp <= 0 || exp < Instant.now().getEpochSecond()) {
            throw new InvalidTokenException("token expired");
        }
        return new TokenClaims(subject, role, uid, exp);
    }

    private String encodeJson(JsonNode node) throws Exception {
        return B64_ENCODER.encodeToString(objectMapper.writeValueAsBytes(node));
    }

    private byte[] sign(String signingInput) throws Exception {
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
        return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
    }
}