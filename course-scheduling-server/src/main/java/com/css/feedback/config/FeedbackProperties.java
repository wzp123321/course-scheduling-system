package com.css.feedback.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 使用反馈配置：反馈数据目录与开发者收件箱访问口令。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.feedback")
public class FeedbackProperties {

    /** 反馈 JSON 文件存储目录。 */
    private String dir = "./data/feedback";

    /** 开发者收件箱口令；为空时收件箱接口不可用。 */
    private String developerToken = "";
}
