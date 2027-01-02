package com.css.auth.controller;

import com.css.auth.dto.LoginRequest;
import com.css.auth.dto.RefreshTokenRequest;
import com.css.auth.dto.RegisterRequest;
import com.css.auth.dto.WechatBindRequest;
import com.css.auth.service.AuthService;
import com.css.auth.service.WechatAuthService;
import com.css.auth.vo.LoginResultVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 注册 / 登录 / 微信绑定接口（api-contract.md §2.1、§2.2、§2.2b、§2.2c）。
 * 公开端点（SecurityConfig 放行，不要求 Authorization），写请求仍要求 X-Source-Client。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final WechatAuthService wechatAuthService;

    public AuthController(AuthService authService, WechatAuthService wechatAuthService) {
        this.authService = authService;
        this.wechatAuthService = wechatAuthService;
    }

    /** POST /api/auth/register 注册并登录。 */
    @PostMapping("/register")
    public ApiResponse<LoginResultVO> register(@Valid @RequestBody RegisterRequest request,
                                               SourceClient sourceClient) {
        return ApiResponse.ok(authService.register(request, sourceClient));
    }

    /** POST /api/auth/login 登录（来源地址取 getRemoteAddr()，不信任 X-Forwarded-For）。 */
    @PostMapping("/login")
    public ApiResponse<LoginResultVO> login(@Valid @RequestBody LoginRequest request,
                                            SourceClient sourceClient,
                                            HttpServletRequest httpRequest) {
        return ApiResponse.ok(authService.login(request, sourceClient, httpRequest.getRemoteAddr()));
    }

    /** POST /api/auth/refresh 令牌失效后换发新令牌（验签 + 账号状态 + 令牌版本校验）。 */
    @PostMapping("/refresh")
    public ApiResponse<LoginResultVO> refresh(@Valid @RequestBody RefreshTokenRequest request,
                                              SourceClient sourceClient) {
        return ApiResponse.ok(authService.refresh(request.token()));
    }

    /**
     * POST /api/auth/wechat/bind 小程序微信绑定并登录（公开端点，需 X-Source-Client: miniapp）。
     * 请求体 { code, phone, password }；成功返回新令牌与教师信息（含 openid）。
     */
    @PostMapping("/wechat/bind")
    public ApiResponse<LoginResultVO> wechatBind(@Valid @RequestBody WechatBindRequest request,
                                                 SourceClient sourceClient,
                                                 HttpServletRequest httpRequest) {
        return ApiResponse.ok(wechatAuthService.bind(request, httpRequest.getRemoteAddr()));
    }

    /** POST /api/auth/wechat/unbind 解绑当前教师的微信 openid（需登录）。 */
    @PostMapping("/wechat/unbind")
    public ApiResponse<Void> wechatUnbind(@CurrentTeacher LoginTeacher teacher) {
        wechatAuthService.unbind(teacher.id());
        return ApiResponse.ok();
    }

    /** POST /api/auth/logout 登出并吊销当前账号已签发的全部令牌（需登录）。 */
    @PostMapping("/logout")
    public ApiResponse<Void> logout(@CurrentTeacher LoginTeacher teacher) {
        authService.logout(teacher.id());
        return ApiResponse.ok();
    }
}
