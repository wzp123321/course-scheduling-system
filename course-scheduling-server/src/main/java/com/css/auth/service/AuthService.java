package com.css.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.dto.LoginRequest;
import com.css.auth.dto.RegisterRequest;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.auth.vo.LoginResultVO;
import com.css.auth.vo.TeacherVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.JwtTokenProvider;
import com.css.common.security.LoginTeacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.slot.mapper.DefaultSlotMapper;
import com.css.slot.mapper.SlotMapper;
import com.css.slot.service.SlotDefaults;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 教师注册 / 登录（backend-design.md §3.1、api-contract.md §2.1–§2.2）。
 */
@Service
public class AuthService {

    private final TeacherMapper teacherMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final SlotMapper slotMapper;
    private final DefaultSlotMapper defaultSlotMapper;

    public AuthService(TeacherMapper teacherMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider jwtTokenProvider,
                       SlotMapper slotMapper,
                       DefaultSlotMapper defaultSlotMapper) {
        this.teacherMapper = teacherMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.slotMapper = slotMapper;
        this.defaultSlotMapper = defaultSlotMapper;
    }

    /**
     * 注册并登录：手机号查重（含捕获唯一键冲突 → 40901）→ BCrypt 哈希 → 画像完成标记 →
     * 写 last_login_at → 签发 JWT → 返回 LoginResultVO。
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginResultVO register(RegisterRequest req, SourceClient source) {
        String phone = req.phone();
        Long existing = teacherMapper.selectCount(
                new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, phone));
        if (existing != null && existing > 0) {
            throw BizException.of(ErrorCode.PHONE_EXISTS);
        }

        String name = normalize(req.name());
        String city = normalize(req.city());
        LocalDateTime now = DateTimeUtil.now();

        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash(passwordEncoder.encode(req.password()));
        teacher.setName(name);
        teacher.setCity(city);
        teacher.setProfileCompleted(!name.isEmpty() && !city.isEmpty());
        teacher.setLastLoginAt(now);
        teacher.setCreatedAt(now);
        teacher.setUpdatedAt(now);
        try {
            teacherMapper.insert(teacher);
        } catch (DuplicateKeyException ex) {
            // 并发注册同一手机号：uk_teacher_phone 冲突统一转 40901
            throw BizException.of(ErrorCode.PHONE_EXISTS);
        }

        SlotDefaults.seed(slotMapper, defaultSlotMapper, teacher.getId());

        String token = jwtTokenProvider.generate(teacher.getId(), teacher.getPhone());
        return new LoginResultVO(token, TeacherVO.from(teacher));
    }

    /**
     * 登录：手机号不存在与密码不符统一 40102（不区分提示）；成功更新 last_login_at 并签发 JWT。
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginResultVO login(LoginRequest req, SourceClient source) {
        Teacher teacher = teacherMapper.selectOne(
                new LambdaQueryWrapper<Teacher>()
                        .eq(Teacher::getPhone, req.phone())
                        .isNull(Teacher::getDeletedAt));
        if (teacher == null || !passwordEncoder.matches(req.password(), teacher.getPasswordHash())) {
            throw BizException.of(ErrorCode.LOGIN_FAILED);
        }

        LocalDateTime now = DateTimeUtil.now();
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacher.getId())
                .set(Teacher::getLastLoginAt, now)
                .set(Teacher::getUpdatedAt, now));
        teacher.setLastLoginAt(now);
        teacher.setUpdatedAt(now);
        SlotDefaults.seed(slotMapper, defaultSlotMapper, teacher.getId());

        int tokenVersion = teacher.getTokenVersion() == null ? 0 : teacher.getTokenVersion();
        String token = jwtTokenProvider.generate(teacher.getId(), teacher.getPhone(), tokenVersion);
        return new LoginResultVO(token, TeacherVO.from(teacher));
    }

    /**
     * 令牌失效后换发新令牌：验签（允许已过期）→ 校验账号存在、未注销、令牌版本一致 → 签发新 JWT。
     * 账号注销、改密或版本变更后旧令牌一律拒绝，不绕过注销失效口径。
     */
    public LoginResultVO refresh(String expiredToken) {
        LoginTeacher parsed;
        try {
            parsed = jwtTokenProvider.parseExpired(expiredToken);
        } catch (RuntimeException ex) {
            throw BizException.of(ErrorCode.UNAUTHENTICATED);
        }
        Teacher teacher = teacherMapper.selectById(parsed.id());
        int currentVersion = teacher == null || teacher.getTokenVersion() == null
                ? 0 : teacher.getTokenVersion();
        if (teacher == null || teacher.getDeletedAt() != null
                || parsed.tokenVersion() != currentVersion) {
            throw BizException.of(ErrorCode.UNAUTHENTICATED);
        }
        String token = jwtTokenProvider.generate(teacher.getId(), teacher.getPhone(), currentVersion);
        return new LoginResultVO(token, TeacherVO.from(teacher));
    }

    /** null / 空白归一化为空串，并去除首尾空白。 */
    static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
