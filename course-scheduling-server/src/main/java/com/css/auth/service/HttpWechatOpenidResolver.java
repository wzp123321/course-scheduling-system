package com.css.auth.service;

import com.css.common.config.WechatProperties;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

/**
 * 微信 jscode2session 适配器：{@code GET https://api.weixin.qq.com/sns/jscode2session}。
 * <ul>
 *   <li>appid / secret 任一为空直接 40105，不发起外部请求；</li>
 *   <li>微信返回 errcode 非 0、openid 为空、网络异常或非 2xx 一律 40104（对外文案统一，不暴露 errmsg 与密钥）；</li>
 *   <li>不跟随重定向；连接与读取超时取 app.wechat.timeout-ms。</li>
 * </ul>
 */
@Component
public class HttpWechatOpenidResolver implements WechatOpenidResolver {

    private static final String JSCODE2SESSION_URL = "https://api.weixin.qq.com/sns/jscode2session";

    private final WechatProperties properties;
    private final RestClient restClient;

    /** 多构造器场景必须显式标注注入入口，否则 Spring 回退无参构造器并抛 No default constructor。 */
    @Autowired
    public HttpWechatOpenidResolver(WechatProperties properties) {
        this(properties, newRestClient(properties));
    }

    /** 测试可传入绑定到 MockRestServiceServer 的 RestClient。 */
    HttpWechatOpenidResolver(WechatProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    private static RestClient newRestClient(WechatProperties properties) {
        long timeoutMs = Math.max(1L, properties.getTimeoutMs());
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));
        // 微信 jscode2session 的响应 Content-Type 是 text/plain（即使 body 是 JSON），
        // 默认 Jackson 转换器只认 application/json 会抛 UnknownContentTypeException，
        // 这里加一个同时支持 text/plain 的转换器兜底。
        MappingJackson2HttpMessageConverter wechatJsonConverter = new MappingJackson2HttpMessageConverter();
        wechatJsonConverter.setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .messageConverters(converters -> converters.add(0, wechatJsonConverter))
                .build();
    }

    @Override
    public String resolveOpenid(String code) {
        if (!properties.configured()) {
            throw BizException.of(ErrorCode.WECHAT_NOT_CONFIGURED);
        }
        if (code == null || code.isBlank()) {
            throw BizException.of(ErrorCode.WECHAT_AUTH_FAILED);
        }
        URI uri = UriComponentsBuilder.fromUriString(JSCODE2SESSION_URL)
                .queryParam("appid", properties.getAppid())
                .queryParam("secret", properties.getSecret())
                .queryParam("js_code", code.trim())
                .queryParam("grant_type", "authorization_code")
                .build()
                .encode()
                .toUri();
        JsonNode body;
        try {
            body = restClient.get().uri(uri).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException | ResourceAccessException ex) {
            throw BizException.of(ErrorCode.WECHAT_AUTH_FAILED);
        }
        if (body == null) {
            throw BizException.of(ErrorCode.WECHAT_AUTH_FAILED);
        }
        JsonNode errcode = body.get("errcode");
        String openid = body.path("openid").asText("");
        if ((errcode != null && errcode.asInt(0) != 0) || openid.isBlank()) {
            throw BizException.of(ErrorCode.WECHAT_AUTH_FAILED);
        }
        return openid;
    }
}
