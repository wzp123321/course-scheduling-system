package com.css.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序配置：app.wechat.appid / secret / timeout-ms。
 * appid 与 secret 为空表示本环境未启用微信登录，绑定接口返回 40105（未配置），小程序仍可用手机号密码登录。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.wechat")
public class WechatProperties {

    /** 小程序 AppID（非敏感，可由 APP_WECHAT_APPID 注入）。 */
    private String appid = "";

    /** 小程序 AppSecret（敏感，仅由环境变量注入，不落库不写日志）。 */
    private String secret = "";

    /** 调用 jscode2session 的连接与读取超时（毫秒）。 */
    private long timeoutMs = 3000L;

    /** appid 与 secret 均非空才视为已配置。 */
    public boolean configured() {
        return appid != null && !appid.isBlank() && secret != null && !secret.isBlank();
    }
}
