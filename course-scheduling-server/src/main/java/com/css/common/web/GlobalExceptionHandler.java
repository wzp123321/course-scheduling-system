package com.css.common.web;

import com.css.common.security.SecurityAuditLogger;
import com.css.common.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 全局异常处理：所有业务/校验错误统一 HTTP 200 + 非 0 code（仅 40101 为 HTTP 401）。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 业务异常：服务端完整记录异常信息，并把具体业务 message 返回给前端展示。 */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Object>> handleBizException(BizException ex, HttpServletRequest request) {
        ErrorCode errorCode = ex.getErrorCode();
        String context = requestContext(request);
        if (errorCode == ErrorCode.INTERNAL_ERROR) {
            log.error("业务异常(内部错误): {} code={} message={}", context, errorCode.getCode(), ex.getMessage(), ex);
            SecurityAuditLogger.audit("INTERNAL_ERROR", request, "code=" + errorCode.getCode());
        } else {
            log.info("业务异常: {} code={} message={}", context, errorCode.getCode(), ex.getMessage());
        }
        return ResponseEntity.status(errorCode.getHttpStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResponse.fail(errorCode, ex.getMessage(), ex.getData()));
    }

    /** DTO 上的 Jakarta Validation 校验失败 → 40001 + data.fieldErrors。 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ApiResponse<Object> handleBindException(BindException ex) {
        List<FieldErrorVO> errors = new ArrayList<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.add(new FieldErrorVO(fieldError.getField(), fieldError.getDefaultMessage()));
        }
        for (ObjectError objectError : ex.getBindingResult().getGlobalErrors()) {
            errors.add(new FieldErrorVO(objectError.getObjectName(), objectError.getDefaultMessage()));
        }
        return paramInvalid(errors);
    }

    /** 方法参数级约束校验失败 → 40001 + data.fieldErrors。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ApiResponse<Object> handleConstraintViolation(ConstraintViolationException ex) {
        List<FieldErrorVO> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            errors.add(new FieldErrorVO(lastNodeName(violation.getPropertyPath()), violation.getMessage()));
        }
        return paramInvalid(errors);
    }

    /** 缺少必填查询/表单参数 → 40001。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ApiResponse<Object> handleMissingParam(MissingServletRequestParameterException ex) {
        return paramInvalid(List.of(new FieldErrorVO(ex.getParameterName(), "缺少必填参数")));
    }

    /** 缺少路径变量 → 40001。 */
    @ExceptionHandler(MissingPathVariableException.class)
    public ApiResponse<Object> handleMissingPathVariable(MissingPathVariableException ex) {
        return paramInvalid(List.of(new FieldErrorVO(ex.getVariableName(), "缺少路径参数")));
    }

    /** 参数类型不匹配 → 40001。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ApiResponse<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String name = ex.getName() == null ? "" : ex.getName();
        return paramInvalid(List.of(new FieldErrorVO(name, "参数类型不正确")));
    }

    /** multipart 缺少必填部件 → 40001。 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ApiResponse<Object> handleMissingPart(MissingServletRequestPartException ex) {
        return paramInvalid(List.of(new FieldErrorVO(ex.getRequestPartName(), "缺少必填部件")));
    }

    /** 请求体格式非法（JSON 解析失败、类型不匹配） → 40004。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ApiResponse<Object> handleNotReadable(HttpMessageNotReadableException ex) {
        log.debug("请求体解析失败: {}", ex.getMessage());
        return ApiResponse.fail(ErrorCode.BODY_UNREADABLE, ErrorCode.BODY_UNREADABLE.getDefaultMessage(), null);
    }

    /** 请求媒体类型不支持 / multipart 解析失败 → 40004。 */
    @ExceptionHandler({HttpMediaTypeNotSupportedException.class, MultipartException.class})
    public ApiResponse<Object> handleUnreadableBody(Exception ex) {
        log.debug("请求体解析失败: {}", ex.getMessage());
        return ApiResponse.fail(ErrorCode.BODY_UNREADABLE, ErrorCode.BODY_UNREADABLE.getDefaultMessage(), null);
    }

    /** 上传文件超过大小限制 → 40005。 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ApiResponse<Object> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        return ApiResponse.fail(ErrorCode.UPLOAD_INVALID, ErrorCode.UPLOAD_INVALID.getDefaultMessage(), null);
    }

    /** 未匹配路径：按 Spring 默认 404 处理，不包装为统一响应体。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Void> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(404).build();
    }

    /** 请求方法不支持：按 Spring 默认 405 处理。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(405).build();
    }

    /** 数据完整性冲突（唯一键/外键/非空约束）：记 warn 与请求上下文，返回 50000，不泄漏 SQL 细节。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ApiResponse<Object> handleDataIntegrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("数据完整性冲突: {}", requestContext(request), ex);
        return ApiResponse.fail(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getDefaultMessage(), null);
    }

    /** 兜底：记录 error 日志与审计，HTTP 200 + 50000，不泄漏堆栈。 */
    @ExceptionHandler(Exception.class)
    public ApiResponse<Object> handleUnexpected(Exception ex, HttpServletRequest request) {
        String context = requestContext(request);
        log.error("未捕获异常: {}", context, ex);
        SecurityAuditLogger.audit("INTERNAL_ERROR", request, context);
        return ApiResponse.fail(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getDefaultMessage(), null);
    }

    private static String requestContext(HttpServletRequest request) {
        if (request == null) {
            return "traceId=" + TraceContext.get() + " method=- uri=-";
        }
        return "traceId=" + TraceContext.get() + " method=" + request.getMethod()
                + " uri=" + SecurityAuditLogger.safeDetail(request.getRequestURI());
    }

    private static ApiResponse<Object> paramInvalid(List<FieldErrorVO> errors) {
        log.debug("参数校验失败: code={} fieldErrors={}", ErrorCode.PARAM_INVALID.getCode(), errors);
        Map<String, Object> data = Map.of("fieldErrors", errors == null ? List.of() : errors);
        return ApiResponse.fail(ErrorCode.PARAM_INVALID, ErrorCode.PARAM_INVALID.getDefaultMessage(), data);
    }

    private static String lastNodeName(Path path) {
        String name = "";
        if (path != null) {
            for (Path.Node node : path) {
                if (node.getName() != null && !node.getName().isBlank()) {
                    name = node.getName();
                }
            }
        }
        return name;
    }
}
