package com.css.common.config;

import com.css.common.file.UploadUrlSignatureFilter;
import com.css.common.file.UploadUrlSigner;
import com.css.common.security.JwtAuthenticationFilter;
import com.css.common.security.TeacherAuthLookup;
import com.css.common.security.JwtTokenProvider;
import com.css.common.security.RestAuthenticationEntryPoint;
import com.css.common.security.SecurityRateLimitFilter;
import com.css.common.security.SourceClientFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Spring Security 过滤链：
 * - 无状态会话、关闭 csrf/httpBasic/formLogin；统一安全响应头（CSP / frame / referrer / nosniff / no-store）；
 * - 仅 POST /api/auth/register、POST /api/auth/login、POST /api/auth/refresh、
 *   POST /api/auth/wechat/bind、GET /uploads/**（需短期签名，见 UploadUrlSignatureFilter）、
 *   /error 放行，其余 /api/** 需 JWT；
 * - 无令牌统一由 RestAuthenticationEntryPoint 输出 HTTP 401 + {"code":40101,...}；
 * - JwtAuthenticationFilter → SourceClientFilter（写请求 X-Source-Client 校验）→ SecurityRateLimitFilter（敏感端点限流）。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String CSP_POLICY = "default-src 'self'; script-src 'self'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; "
            + "font-src 'self' data:; frame-ancestors 'self'; base-uri 'self'; form-action 'self'";

    private final JwtTokenProvider jwtTokenProvider;
    private final TeacherAuthLookup teacherAuthLookup;
    private final ObjectMapper objectMapper;
    private final UploadUrlSigner uploadUrlSigner;

    public SecurityConfig(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper,
                          TeacherAuthLookup teacherAuthLookup, UploadUrlSigner uploadUrlSigner) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.teacherAuthLookup = teacherAuthLookup;
        this.objectMapper = objectMapper;
        this.uploadUrlSigner = uploadUrlSigner;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // 过滤器在 SecurityConfig 内 new 实例（不加 @Component），避免被 Servlet 容器重复注册
        JwtAuthenticationFilter jwtAuthenticationFilter = new JwtAuthenticationFilter(jwtTokenProvider, teacherAuthLookup);
        SourceClientFilter sourceClientFilter = new SourceClientFilter(objectMapper);
        SecurityRateLimitFilter rateLimitFilter = new SecurityRateLimitFilter(objectMapper);
        UploadUrlSignatureFilter uploadUrlSignatureFilter = new UploadUrlSignatureFilter(uploadUrlSigner);
        RestAuthenticationEntryPoint authenticationEntryPoint = new RestAuthenticationEntryPoint(objectMapper);

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .frameOptions(frame -> frame.sameOrigin())
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.SAME_ORIGIN))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP_POLICY)))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(authenticationEntryPoint))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
                                "/api/auth/wechat/bind").permitAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().authenticated())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(sourceClientFilter, JwtAuthenticationFilter.class)
                .addFilterAfter(rateLimitFilter, SourceClientFilter.class)
                .addFilterAfter(uploadUrlSignatureFilter, SecurityRateLimitFilter.class);

        return http.build();
    }
}
