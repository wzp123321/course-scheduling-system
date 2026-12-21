package com.css.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * JWT 配置：app.jwt.secret（≥32 字节）、app.jwt.expire-minutes（默认 10080 = 7 天）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

    /** HS256 签名密钥，部署时必须替换为随机长密钥（≥ 32 字节）。 */
    private String secret = "change-me-to-a-random-secret-at-least-32-bytes-long!!";

    /** 令牌有效期（分钟），默认 7 天。 */
    private long expireMinutes = 10080L;
}
