package com.css.common.security;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 解析 Authorization: Bearer &lt;jwt&gt; → 校验教师账号仍存在 → SecurityContext（principal 为 LoginTeacher）。
 * 失败/缺失/账号已不存在时不抛异常、清空上下文，由 RestAuthenticationEntryPoint 统一输出 HTTP 401 + 40101。
 * 注意：不注册为 @Component，避免被 Servlet 容器重复注册为 Filter。
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final TeacherMapper teacherMapper;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, TeacherMapper teacherMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.teacherMapper = teacherMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            try {
                LoginTeacher loginTeacher = jwtTokenProvider.parse(token);
                Teacher teacher = teacherMapper.selectById(loginTeacher.id());
                int currentVersion = teacher == null || teacher.getTokenVersion() == null
                        ? 0 : teacher.getTokenVersion();
                if (teacher == null || teacher.getDeletedAt() != null
                        || loginTeacher.tokenVersion() != currentVersion) {
                    SecurityContextHolder.clearContext();
                } else {
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(loginTeacher, null, List.of());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (JwtException | IllegalArgumentException ex) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
