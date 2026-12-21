package com.css.common.security;

import com.css.common.config.JwtProperties;
import io.jsonwebtoken.Claims;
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
 * JWT 签发 / 解析：HS256，载荷 sub=teacherId、phone，含 iat/exp。
 * 签名错误、过期、格式错误一律抛 {@link JwtException}。
 */
@Component
public class JwtTokenProvider {

    private static final String CLAIM_PHONE = "phone";

    private final SecretKey key;
    private final long expireMinutes;

    public JwtTokenProvider(JwtProperties properties) {
        String secret = properties == null ? null : properties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret 长度必须不少于 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMinutes = properties.getExpireMinutes();
    }

    /** 签发令牌（有效期取 app.jwt.expire-minutes）。 */
    public String generate(Long teacherId, String phone) {
        if (teacherId == null) {
            throw new IllegalArgumentException("teacherId must not be null");
        }
        Instant now = Instant.now();
        Instant expiration = now.plusSeconds(expireMinutes * 60L);
        return Jwts.builder()
                .subject(String.valueOf(teacherId))
                .claim(CLAIM_PHONE, phone)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiration))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 解析并校验令牌；签名错误/过期/格式错抛 JwtException。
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
            String subject = claims.getSubject();
            if (subject == null || subject.isBlank()) {
                throw new MalformedJwtException("JWT subject is missing");
            }
            Long teacherId = Long.valueOf(subject);
            String phone = claims.get(CLAIM_PHONE, String.class);
            return new LoginTeacher(teacherId, phone);
        } catch (JwtException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MalformedJwtException("Invalid JWT token", ex);
        }
    }

    public long getExpireMinutes() {
        return expireMinutes;
    }
}
