package com.css.common.file;

import com.css.common.config.JwtProperties;
import com.css.common.config.UploadProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * 上传图片访问签名：/uploads/** 不再匿名公开，VO 中返回「路径 + 短期 exp + HMAC 签名」的 URL。
 * 签名密钥由 app.jwt.secret 经域分离派生（不新增必填环境变量），默认有效期 app.upload.signed-url-ttl-seconds。
 * 签名绑定原始路径与过期时间；篡改路径、过期或缺少参数一律拒绝。
 */
@Component
public class UploadUrlSigner {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String KEY_DOMAIN = "upload-url-signing-v1";
    private static final String PARAM_EXP = "exp";
    private static final String PARAM_SIG = "sig";

    private final byte[] signingKey;
    private final long ttlSeconds;

    public UploadUrlSigner(JwtProperties jwtProperties, UploadProperties uploadProperties) {
        String secret = jwtProperties == null ? null : jwtProperties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret 长度必须不少于 32 字节");
        }
        this.signingKey = hmac(secret.getBytes(StandardCharsets.UTF_8), KEY_DOMAIN);
        long configured = uploadProperties == null ? 0L : uploadProperties.getSignedUrlTtlSeconds();
        this.ttlSeconds = configured > 0L ? configured : 600L;
    }

    /** 为已存储的相对路径签发短期可访问 URL；已是绝对地址或非 /uploads/ 开头时原样返回。 */
    public String sign(String rawPath) {
        if (rawPath == null || !rawPath.startsWith("/uploads/")) {
            return rawPath;
        }
        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        String sig = hex(hmac(signingKey, rawPath + "\n" + exp));
        return rawPath + "?" + PARAM_EXP + "=" + exp + "&" + PARAM_SIG + "=" + sig;
    }

    /** 校验 unsignedPath(?exp=&sig=) 的签名与有效期（常量时间比较）。 */
    public boolean verify(String rawPath, String exp, String sig) {
        if (rawPath == null || !rawPath.startsWith("/uploads/") || exp == null || sig == null || sig.isBlank()) {
            return false;
        }
        long expSeconds;
        try {
            expSeconds = Long.parseLong(exp.trim());
        } catch (NumberFormatException ex) {
            return false;
        }
        if (expSeconds < Instant.now().getEpochSecond()) {
            return false;
        }
        String expected = hex(hmac(signingKey, rawPath + "\n" + expSeconds));
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                sig.trim().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC 初始化失败", ex);
        }
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
