package com.css.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.dto.ChangePasswordRequest;
import com.css.auth.dto.DeleteTeacherRequest;
import com.css.auth.dto.GuideAckRequest;
import com.css.auth.dto.UpdateProfileRequest;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.auth.vo.LoginResultVO;
import com.css.auth.vo.TeacherVO;
import com.css.common.security.JwtTokenProvider;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 当前教师画像与密码维护（backend-design.md §3.1、api-contract.md §2.3–§2.5）。
 * 教师身份只来自 JWT（teacherId 由 Controller 从 @CurrentTeacher 传入）。
 */
@Service
public class TeacherService {

    private final TeacherMapper teacherMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    public TeacherService(TeacherMapper teacherMapper, PasswordEncoder passwordEncoder,
                          JwtTokenProvider jwtTokenProvider) {
        this.teacherMapper = teacherMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    /** 当前教师信息；账号不存在 → 40401。 */
    @Transactional(readOnly = true)
    public TeacherVO getMe(Long teacherId) {
        return TeacherVO.from(requireTeacher(teacherId));
    }

    /** 保存画像（首次登录画像引导复用）：保存后 profileCompleted = true；不存在 → 40401。 */
    @Transactional(rollbackFor = Exception.class)
    public TeacherVO updateProfile(Long teacherId, UpdateProfileRequest req) {
        Teacher teacher = requireTeacher(teacherId);
        String name = AuthService.normalize(req.name());
        String city = AuthService.normalize(req.city());
        if (name.isEmpty()) {
            throw BizException.param("name", "姓名不能为空");
        }
        if (city.isEmpty()) {
            throw BizException.param("city", "城市不能为空");
        }

        LocalDateTime now = DateTimeUtil.now();
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacherId)
                .set(Teacher::getName, name)
                .set(Teacher::getCity, city)
                .set(Teacher::getProfileCompleted, true)
                .set(Teacher::getUpdatedAt, now));
        teacher.setName(name);
        teacher.setCity(city);
        teacher.setProfileCompleted(true);
        teacher.setUpdatedAt(now);
        return TeacherVO.from(teacher);
    }

    /**
     * 修改密码：先校验旧密码（错误 → 40103），再判断新密码不得与原密码相同（40001），
     * 最后更新 BCrypt 哈希并在同事务自增 token_version（吊销该账号其他设备的旧令牌），
     * 返回新令牌与教师信息（新令牌以改密时刻为新会话起点）。
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginResultVO changePassword(Long teacherId, ChangePasswordRequest req) {
        Teacher teacher = requireTeacher(teacherId);
        if (!passwordEncoder.matches(req.oldPassword(), teacher.getPasswordHash())) {
            throw BizException.of(ErrorCode.OLD_PASSWORD_WRONG);
        }
        if (req.newPassword().equals(req.oldPassword())) {
            throw BizException.param("newPassword", "新密码不能与原密码相同");
        }

        LocalDateTime now = DateTimeUtil.now();
        int newVersion = (teacher.getTokenVersion() == null ? 0 : teacher.getTokenVersion()) + 1;
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacherId)
                .set(Teacher::getPasswordHash, passwordEncoder.encode(req.newPassword()))
                .set(Teacher::getTokenVersion, newVersion)
                .set(Teacher::getUpdatedAt, now));
        teacher.setTokenVersion(newVersion);
        teacher.setUpdatedAt(now);
        String token = jwtTokenProvider.generate(teacherId, teacher.getPhone(), newVersion);
        return new LoginResultVO(token, TeacherVO.from(teacher));
    }

    /**
     * 注销当前教师账号：校验密码后软删除账号并自增令牌版本，使所有已签发 JWT 立即失效；
     * 保留业务数据用于审计，手机号保持占用不可重复注册。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteMe(Long teacherId, DeleteTeacherRequest req) {
        Teacher teacher = requireTeacher(teacherId);
        if (!passwordEncoder.matches(req.password(), teacher.getPasswordHash())) {
            throw BizException.of(ErrorCode.OLD_PASSWORD_WRONG);
        }
        LocalDateTime now = DateTimeUtil.now();
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacherId)
                .isNull(Teacher::getDeletedAt)
                .set(Teacher::getDeletedAt, now)
                .setSql("token_version = token_version + 1")
                .set(Teacher::getUpdatedAt, now));
    }

    /**
     * 引导已读标记（api-contract.md §2.8 / design.md D2）：按 scene 写当前教师对应列，
     * 仅当该列为空时写入当前时间（条件更新，已有值不覆盖，重复调用幂等）；
     * 只写当前教师本人，响应返回更新后的 TeacherVO；账号不存在 → 40401。
     */
    @Transactional(rollbackFor = Exception.class)
    public TeacherVO ackGuide(Long teacherId, GuideAckRequest req) {
        LocalDateTime now = DateTimeUtil.now();
        LambdaUpdateWrapper<Teacher> update = new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacherId)
                .set(Teacher::getUpdatedAt, now);
        switch (req.scene()) {
            case "ADMIN_CHECKLIST" -> update
                    .isNull(Teacher::getAdminChecklistDismissedAt)
                    .set(Teacher::getAdminChecklistDismissedAt, now);
            case "WORKBENCH" -> update
                    .isNull(Teacher::getWorkbenchGuideSeenAt)
                    .set(Teacher::getWorkbenchGuideSeenAt, now);
            case "MINIAPP" -> update
                    .isNull(Teacher::getMiniappGuideSeenAt)
                    .set(Teacher::getMiniappGuideSeenAt, now);
            default -> throw BizException.param("scene", "scene 仅支持 ADMIN_CHECKLIST / WORKBENCH / MINIAPP");
        }
        teacherMapper.update(null, update);
        return TeacherVO.from(requireTeacher(teacherId));
    }

    private Teacher requireTeacher(Long teacherId) {
        Teacher teacher = teacherId == null ? null : teacherMapper.selectOne(
                new LambdaQueryWrapper<Teacher>()
                        .eq(Teacher::getId, teacherId)
                        .isNull(Teacher::getDeletedAt));
        if (teacher == null) {
            throw BizException.notFound();
        }
        return teacher;
    }
}
