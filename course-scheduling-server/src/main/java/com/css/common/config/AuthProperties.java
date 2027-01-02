package com.css.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 认证安全开关：app.auth.registration-enabled。
 * 默认关闭公开注册（单人单机系统只需初始化一次账号），首次部署可由运维临时注入
 * APP_AUTH_REGISTRATION_ENABLED=true 完成注册，注册后立即关闭。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    /** 是否开放 POST /api/auth/register；生产默认 false。 */
    private boolean registrationEnabled = false;
}
