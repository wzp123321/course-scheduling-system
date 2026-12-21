package com.css.common.config;

import com.css.common.security.CurrentTeacherArgumentResolver;
import com.css.common.security.SourceClientArgumentResolver;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Web MVC 配置：/uploads/** 静态资源映射到上传目录；注册 CurrentTeacher / SourceClient 参数解析器。
 */
@Slf4j
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final UploadProperties uploadProperties;
    private final CurrentTeacherArgumentResolver currentTeacherArgumentResolver;
    private final SourceClientArgumentResolver sourceClientArgumentResolver;

    public WebMvcConfig(UploadProperties uploadProperties,
                        CurrentTeacherArgumentResolver currentTeacherArgumentResolver,
                        SourceClientArgumentResolver sourceClientArgumentResolver) {
        this.uploadProperties = uploadProperties;
        this.currentTeacherArgumentResolver = currentTeacherArgumentResolver;
        this.sourceClientArgumentResolver = sourceClientArgumentResolver;
    }

    /** 启动时确保上传目录存在。 */
    @PostConstruct
    public void ensureUploadDir() {
        Path dir = Paths.get(uploadProperties.getDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            log.warn("创建上传目录失败: {}", dir, ex);
        }
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path dir = Paths.get(uploadProperties.getDir()).toAbsolutePath().normalize();
        String location = dir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentTeacherArgumentResolver);
        resolvers.add(sourceClientArgumentResolver);
    }
}
