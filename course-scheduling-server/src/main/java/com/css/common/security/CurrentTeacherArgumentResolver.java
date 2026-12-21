package com.css.common.security;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 解析 {@code @CurrentTeacher LoginTeacher}：从 SecurityContext 取 principal。
 * 正常请求已由 JwtAuthenticationFilter 拦截，缺失时抛 40101 兜底。
 */
@Component
public class CurrentTeacherArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentTeacher.class)
                && LoginTeacher.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof LoginTeacher loginTeacher) {
            return loginTeacher;
        }
        throw BizException.of(ErrorCode.UNAUTHENTICATED);
    }
}
