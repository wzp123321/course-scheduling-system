package com.css.agent.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 内容指纹：对规范化文本计算 SHA-256 并取前 8 位小写十六进制。
 * <p>用于提示词版本与工具 schema 版本的内容派生，保证相同内容在不同机器、不同构建下得到相同指纹；
 * 规范化统一换行（CRLF/CR → LF）并去除末尾空白，避免编辑器或检出差异造成假变更。</p>
 */
public final class AgentContentFingerprint {

    /** 指纹取值长度（十六进制字符数）。 */
    public static final int SHORT_HEX_LENGTH = 8;

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private AgentContentFingerprint() {
    }

    /** 规范化文本：换行统一为 LF，并去除末尾空白。 */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\r\n", "\n").replace('\r', '\n').stripTrailing();
    }

    /** 规范化内容的 SHA-256 前 8 位小写十六进制（UTF-8 编码）。 */
    public static String shortSha256(String content) {
        String text = content == null ? "" : content;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            char[] out = new char[SHORT_HEX_LENGTH];
            for (int i = 0; i < SHORT_HEX_LENGTH; i++) {
                int value = hash[i / 2] & 0xff;
                out[i] = (i % 2 == 0) ? HEX[value >>> 4] : HEX[value & 0x0f];
            }
            return new String(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 缺少 SHA-256 实现", e);
        }
    }
}
