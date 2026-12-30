package com.css.auth.controller;

import com.css.auth.dto.LoginRequest;
import com.css.auth.dto.RefreshTokenRequest;
import com.css.auth.dto.RegisterRequest;
import com.css.auth.service.AuthService;
import com.css.auth.vo.LoginResultVO;
import com.css.common.enums.SourceClient;
import com.css.common.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 注册 / 登录接口（api-contract.md §2.1、§2.2）。
 * 公开端点（SecurityConfig 放行，不要求 Authorization），写请求仍要求 X-Source-Client。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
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
}
