package com.css.common.security;

import com.css.common.config.JwtProperties;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JwtTokenProvider 单测：签发/解析/过期/篡改/换密钥/格式错/密钥长度校验/会话绝对期限 sst。
 */
class JwtTokenProviderTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-0123456789abc";
    private static final String OTHER_SECRET = "another-secret-another-secret-0123456789abcdef";

    private static JwtTokenProvider provider(String secret, long expireMinutes) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        properties.setExpireMinutes(expireMinutes);
        return new JwtTokenProvider(properties);
    }

    private static JwtTokenProvider provider(String secret, long expireMinutes, long maxSessionDays) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        properties.setExpireMinutes(expireMinutes);
        properties.setMaxSessionDays(maxSessionDays);
        return new JwtTokenProvider(properties);
    }

    @Test
    void generateAndParseRoundTrip() {
        JwtTokenProvider provider = provider(SECRET, 120);
        String token = provider.generate(42L, "13800138000");

        assertNotNull(token);
        assertEquals(3, token.split("\\.").length, "JWT 应为 header.payload.signature 三段");

        LoginTeacher teacher = provider.parse(token);
        assertEquals(42L, teacher.id());
        assertEquals("13800138000", teacher.phone());
    }

    @Test
    void expiredTokenIsRejected() {
        JwtTokenProvider expiredProvider = provider(SECRET, -1);
        String token = expiredProvider.generate(1L, "13800138000");

        JwtException ex = assertThrows(JwtException.class, () -> provider(SECRET, 120).parse(token));
        assertTrue(ex.getMessage() != null);
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtTokenProvider provider = provider(SECRET, 120);
        String token = provider.generate(7L, "13900139000");
        String[] parts = token.split("\\.");
        // 篡改 payload（改一个字符但保持 Base64URL 合法）
        char[] payload = parts[1].toCharArray();
        payload[0] = payload[0] == 'e' ? 'f' : 'e';
        String tamperedPayload = parts[0] + "." + new String(payload) + "." + parts[2];
        assertThrows(JwtException.class, () -> provider.parse(tamperedPayload));

        // 篡改签名（改签名段中间字符，避免只改到 Base64URL 末尾填充位）
        char[] signature = parts[2].toCharArray();
        signature[5] = signature[5] == 'A' ? 'B' : 'A';
        String tamperedSignature = parts[0] + "." + parts[1] + "." + new String(signature);
        assertThrows(JwtException.class, () -> provider.parse(tamperedSignature));
    }

    @Test
    void tokenSignedWithOtherSecretIsRejected() {
        String token = provider(OTHER_SECRET, 120).generate(1L, "13800138000");
        assertThrows(JwtException.class, () -> provider(SECRET, 120).parse(token));
    }

    @Test
    void malformedTokenIsRejected() {
        JwtTokenProvider provider = provider(SECRET, 120);
        assertThrows(JwtException.class, () -> provider.parse("not-a-jwt"));
        assertThrows(JwtException.class, () -> provider.parse(""));
        assertThrows(JwtException.class, () -> provider.parse(null));
        assertThrows(JwtException.class, () -> provider.parse("a.b.c"));
    }

    @Test
    void sessionStartClaimRoundTrip() {
        JwtTokenProvider provider = provider(SECRET, 120);
        long sst = Instant.now().getEpochSecond() - 60L;
        String token = provider.generate(42L, "13800138000", 3, sst);

        assertEquals(sst, provider.sessionStartEpochSecond(token));
        LoginTeacher teacher = provider.parse(token);
        assertEquals(42L, teacher.id());
        assertEquals("13800138000", teacher.phone());
        assertEquals(3, teacher.tokenVersion());
    }

    @Test
    void exceedingMaxSessionDaysIsRejectedByParseAndParseExpired() {
        // max-session-days 配置为 0（非正数）：构造即拒绝
        assertThrows(IllegalStateException.class, () -> provider(SECRET, 120, 0));

        // 极小期限（1 天）：会话起点早于 1 天即拒绝，即便令牌本身未过期
        JwtTokenProvider provider = provider(SECRET, 120, 1);
        long oldSessionStart = Instant.now().getEpochSecond() - 2L * 86400L;
        String token = provider.generate(1L, "13800138000", 0, oldSessionStart);
        assertThrows(MalformedJwtException.class, () -> provider.parse(token));
        assertThrows(MalformedJwtException.class, () -> provider.parseExpired(token));

        // 已过期且会话起点超限：parseExpired 走 ExpiredJwtException 分支同样拒绝
        String expiredOldSession = provider(SECRET, -1, 1).generate(1L, "13800138000", 0, oldSessionStart);
        assertThrows(MalformedJwtException.class, () -> provider.parseExpired(expiredOldSession));
    }

    @Test
    void legacyTokenWithoutSstFallsBackToIssuedAt() {
        JwtTokenProvider provider = provider(SECRET, 120);
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String legacy = Jwts.builder()
                .subject("9")
                .claim("phone", "13800138000")
                .claim("tv", 2)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        assertEquals(now.getEpochSecond(), provider.sessionStartEpochSecond(legacy));
        LoginTeacher teacher = provider.parse(legacy);
        assertEquals(9L, teacher.id());
        assertEquals(2, teacher.tokenVersion());

        // 旧令牌 iat 超过绝对期限同样拒绝
        String legacyOld = Jwts.builder()
                .subject("9")
                .claim("phone", "13800138000")
                .issuedAt(Date.from(now.minus(31, ChronoUnit.DAYS)))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThrows(MalformedJwtException.class, () -> provider.parse(legacyOld));
    }

    @Test
    void shortSecretIsRejectedAtConstruction() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret("too-short");
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider(properties));
    }
}
