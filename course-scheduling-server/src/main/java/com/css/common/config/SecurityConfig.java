package com.css.common.config;

import com.css.auth.mapper.TeacherMapper;
import com.css.common.security.JwtAuthenticationFilter;
import com.css.common.security.JwtTokenProvider;
import com.css.common.security.RestAuthenticationEntryPoint;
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

/**
 * Spring Security 过滤链：
 * - 无状态会话、关闭 csrf/httpBasic/formLogin；
 * - 仅 POST /api/auth/register、POST /api/auth/login、POST /api/auth/refresh、
 *   POST /api/auth/wechat/bind、GET /uploads/**、/error 放行，其余 /api/** 需 JWT；
 * - 无令牌统一由 RestAuthenticationEntryPoint 输出 HTTP 401 + {"code":40101,...}；
 * - JwtAuthenticationFilter → SourceClientFilter（写请求 X-Source-Client 校验）。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtTokenProvider jwtTokenProvider;
    private final TeacherMapper teacherMapper;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper, TeacherMapper teacherMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.teacherMapper = teacherMapper;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // 过滤器在 SecurityConfig 内 new 实例（不加 @Component），避免被 Servlet 容器重复注册
        JwtAuthenticationFilter jwtAuthenticationFilter = new JwtAuthenticationFilter(jwtTokenProvider, teacherMapper);
        SourceClientFilter sourceClientFilter = new SourceClientFilter(objectMapper);
        RestAuthenticationEntryPoint authenticationEntryPoint = new RestAuthenticationEntryPoint(objectMapper);

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(authenticationEntryPoint))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
                                "/api/auth/wechat/bind").permitAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().authenticated())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(sourceClientFilter, JwtAuthenticationFilter.class);

        return http.build();
    }
}
