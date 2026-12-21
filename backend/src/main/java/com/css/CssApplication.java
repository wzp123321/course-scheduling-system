package com.css;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

/**
 * 独立教师课程管理系统后端启动类。
 * 设置 JVM 默认时区为 Asia/Shanghai，保证 LocalDate.now() / LocalDateTime.now() 即东八区。
 */
@SpringBootApplication
@EnableScheduling
public class CssApplication {

    public static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";

    @PostConstruct
    public void initTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(DEFAULT_TIME_ZONE));
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone(DEFAULT_TIME_ZONE));
        SpringApplication.run(CssApplication.class, args);
    }
}
