package com.css.common.security;

import com.css.common.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * JWT 签发 / 解析：HS256，载荷 sub=teacherId、phone、tv（令牌版本）、sst（会话起始时间）。
 * 签名错误、过期、格式错误、会话超过绝对期限一律抛 {@link JwtException}。
 */
@Component
public class JwtTokenProvider {

    private static final String CLAIM_PHONE = "phone";
    private static final String CLAIM_TOKEN_VERSION = "tv";
    private static final String CLAIM_SESSION_START = "sst";
    private static final String DEV_PLACEHOLDER_SECRET = "change-me-to-a-random-secret-at-least-32-bytes-long!!";

    private final SecretKey key;
    private final long expireMinutes;
    private final long maxSessionSeconds;

    public JwtTokenProvider(JwtProperties properties) {
        String secret = properties == null ? null : properties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret 长度必须不少于 32 字节");
        }
        if (DEV_PLACEHOLDER_SECRET.equals(secret)) {
            throw new IllegalStateException("app.jwt.secret 不可使用开发占位密钥，请注入随机密钥");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMinutes = properties.getExpireMinutes();
        this.maxSessionSeconds = properties.getMaxSessionDays() * 86400L;
        if (maxSessionSeconds <= 0L) {
            throw new IllegalStateException("app.jwt.max-session-days 必须大于 0");
        }
    }

    /** 签发令牌（有效期取 app.jwt.expire-minutes，令牌版本默认 0，会话起点为当前时间）。 */
    public String generate(Long teacherId, String phone) {
        return generate(teacherId, phone, 0);
    }

    /** 签发令牌并绑定账号令牌版本，会话起点为当前时间（新会话）。 */
    public String generate(Long teacherId, String phone, int tokenVersion) {
        return generate(teacherId, phone, tokenVersion, Instant.now().getEpochSecond());
    }

    /** 签发令牌并绑定账号令牌版本和会话起点；刷新时透传原 sst，保证会话绝对期限不可延长。 */
    public String generate(Long teacherId, String phone, int tokenVersion, long sessionStartEpochSecond) {
        if (teacherId == null) {
            throw new IllegalArgumentException("teacherId must not be null");
        }
        Instant now = Instant.now();
        Instant expiration = now.plusSeconds(expireMinutes * 60L);
        return Jwts.builder()
                .subject(String.valueOf(teacherId))
                .claim(CLAIM_PHONE, phone)
                .claim(CLAIM_TOKEN_VERSION, tokenVersion)
                .claim(CLAIM_SESSION_START, sessionStartEpochSecond)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiration))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 解析并校验令牌；签名错误/过期/格式错/会话超过绝对期限抛 JwtException。
     */
    public LoginTeacher parse(String token) {
        if (token == null || token.isBlank()) {
            throw new MalformedJwtException("JWT token is missing");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            assertSessionWithinLimit(claims);
            return toLoginTeacher(claims);
        } catch (JwtException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MalformedJwtException("Invalid JWT token", ex);
        }
    }

    /**
     * 解析已过期但签名合法的令牌（用于刷新换取新令牌）。
     * 签名错误、格式非法或会话超过绝对期限仍抛 JwtException；账号状态与令牌版本由 AuthService 二次校验。
     */
    public LoginTeacher parseExpired(String token) {
        if (token == null || token.isBlank()) {
            throw new MalformedJwtException("JWT token is missing");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            assertSessionWithinLimit(claims);
            return toLoginTeacher(claims);
        } catch (ExpiredJwtException ex) {
            Claims claims = ex.getClaims();
            assertSessionWithinLimit(claims);
            return toLoginTeacher(claims);
        } catch (JwtException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MalformedJwtException("Invalid JWT token", ex);
        }
    }

    /**
     * 读取令牌会话起始时间（epoch 秒）：允许令牌已过期，优先取 sst，旧令牌缺失时回落 iat。
     */
    public long sessionStartEpochSecond(String token) {
        if (token == null || token.isBlank()) {
            throw new MalformedJwtException("JWT token is missing");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return sessionStartEpochSecond(claims);
        } catch (ExpiredJwtException ex) {
            return sessionStartEpochSecond(ex.getClaims());
        } catch (JwtException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MalformedJwtException("Invalid JWT token", ex);
        }
    }

    private void assertSessionWithinLimit(Claims claims) {
        long sessionStart = sessionStartEpochSecond(claims);
        if (Instant.now().getEpochSecond() - sessionStart > maxSessionSeconds) {
            throw new MalformedJwtException("JWT session has exceeded maximum lifetime");
        }
    }

    private long sessionStartEpochSecond(Claims claims) {
        Object sst = claims.get(CLAIM_SESSION_START);
        if (sst instanceof Number number) {
            return number.longValue();
        }
        Date issuedAt = claims.getIssuedAt();
        if (issuedAt == null) {
            throw new MalformedJwtException("JWT session start is missing");
        }
        return issuedAt.toInstant().getEpochSecond();
    }

    private LoginTeacher toLoginTeacher(Claims claims) {
        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new MalformedJwtException("JWT subject is missing");
        }
        Long teacherId = Long.valueOf(subject);
        String phone = claims.get(CLAIM_PHONE, String.class);
        Object tv = claims.get(CLAIM_TOKEN_VERSION);
        int tokenVersion = tv instanceof Number number ? number.intValue() : 0;
        return new LoginTeacher(teacherId, phone, tokenVersion);
    }

    public long getExpireMinutes() {
        return expireMinutes;
    }
}
