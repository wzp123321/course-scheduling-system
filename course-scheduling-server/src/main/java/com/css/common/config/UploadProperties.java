package com.css.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 上传配置：app.upload.dir / max-file-size / allowed-extensions。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.upload")
public class UploadProperties {

    /** 上传根目录（相对后端启动目录或绝对路径）。 */
    private String dir = "./data/uploads";

    /** 单文件最大字节数，默认 5MB。 */
    private long maxFileSize = 5L * 1024 * 1024;

    /** 允许的图片扩展名（小写、不含点）。 */
    private List<String> allowedExtensions = new ArrayList<>(List.of("jpg", "jpeg", "png", "webp", "gif"));

    /** 图片访问签名有效期（秒），默认 10 分钟。 */
    private long signedUrlTtlSeconds = 600L;

    /** 允许的扩展名集合（全小写）。 */
    public Set<String> allowedExtensionSet() {
        Set<String> set = new LinkedHashSet<>();
        if (allowedExtensions != null) {
            for (String ext : allowedExtensions) {
                if (ext != null && !ext.isBlank()) {
                    set.add(ext.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return set;
    }
}
