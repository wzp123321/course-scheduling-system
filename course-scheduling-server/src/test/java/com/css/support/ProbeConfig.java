package com.css.support;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.security.SourceClientContext;
import com.css.common.web.ApiResponse;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 测试专用探针接口（仅 test classpath，需 @Import 才注册），用于验证安全基座与统一响应/异常处理。
 */
@TestConfiguration(proxyBeanMethods = false)
public class ProbeConfig {

    public record ProbeRequest(@NotBlank(message = "name 不能为空") String name) {
    }

    /**
     * 作为 @TestConfiguration 的成员类，仅在被 @Import 时随 ProbeConfig 一起注册为 bean。
     */
    @RestController
    @RequestMapping("/api/test/probe")
    public static class ProbeController {

        @PostMapping("/me")
        public ApiResponse<Map<String, Object>> me(@CurrentTeacher LoginTeacher teacher) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("teacherId", teacher.id());
            data.put("phone", teacher.phone());
            return ApiResponse.ok(data);
        }

        @PostMapping("/echo")
        public ApiResponse<Map<String, Object>> echo(@CurrentTeacher LoginTeacher teacher,
                                                     SourceClient sourceClient,
                                                     @RequestBody Map<String, Object> body) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("teacherId", teacher.id());
            data.put("sourceClient", sourceClient.getCode());
            data.put("contextClient", SourceClientContext.current().getCode());
            data.put("body", body);
            return ApiResponse.ok(data);
        }

        @PostMapping("/validate")
        public ApiResponse<Object> validate(@Valid @RequestBody ProbeRequest request) {
            return ApiResponse.ok(Map.of("name", request.name()));
        }

        @PostMapping("/source-only")
        public ApiResponse<Object> sourceOnly(SourceClient sourceClient) {
            return ApiResponse.ok(Map.of("sourceClient", sourceClient.getCode()));
        }

        @PostMapping("/biz")
        public ApiResponse<Object> biz() {
            throw BizException.notFound("学生");
        }

        @PostMapping("/internal-error")
        public ApiResponse<Object> internalError() {
            throw BizException.of(ErrorCode.INTERNAL_ERROR, "文件保存失败，请重试");
        }
    }
}
