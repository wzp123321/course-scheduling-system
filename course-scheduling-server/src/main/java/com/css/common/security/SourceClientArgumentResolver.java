package com.css.common.security;

import com.css.common.enums.SourceClient;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 解析 Controller 写接口参数 {@code SourceClient source}：从 request attribute 取（SourceClientFilter 写入）。
 * 缺失（如 GET 请求或过滤器未执行）抛 40003。
 */
@Component
public class SourceClientArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return SourceClient.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Object attribute = webRequest.getAttribute(SourceClientContext.REQUEST_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (attribute instanceof SourceClient sourceClient) {
            return sourceClient;
        }
        throw BizException.of(ErrorCode.SOURCE_CLIENT_INVALID);
    }
}
