package com.css.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.dto.WechatBindRequest;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.auth.vo.LoginResultVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 小程序微信绑定（api-contract.md §2.2b–§2.2c）：
 * 主账号仍是手机号，openid 只是附属标识；绑定成功即视为一次登录并签发 JWT。
 */
@Service
public class WechatAuthService {

    private final TeacherMapper teacherMapper;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptGuard loginAttemptGuard;
    private final WechatOpenidResolver wechatOpenidResolver;
    private final AuthService authService;

    public WechatAuthService(TeacherMapper teacherMapper,
                             PasswordEncoder passwordEncoder,
                             LoginAttemptGuard loginAttemptGuard,
                             WechatOpenidResolver wechatOpenidResolver,
                             AuthService authService) {
        this.teacherMapper = teacherMapper;
        this.passwordEncoder = passwordEncoder;
        this.loginAttemptGuard = loginAttemptGuard;
        this.wechatOpenidResolver = wechatOpenidResolver;
        this.authService = authService;
    }

    /**
     * 用 wx.login 的 code 换 openid，并用手机号 + 密码确认教师身份后完成绑定与登录：
     * <ol>
     *   <li>code → openid：未配置 AppID/AppSecret 40105，凭证无效或微信接口异常 40104；</li>
     *   <li>手机号不存在 40106（仅本接口：给出「请先在电脑端注册」提示），仍计一次失败防探测；</li>
     *   <li>密码错误与失败退避 40102（不区分密码错与退避）；</li>
     *   <li>openid 已被其他教师占用 40904（含并发唯一键冲突）；</li>
     *   <li>已绑定同一微信时幂等成功，不重复写库。</li>
     * </ol>
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginResultVO bind(WechatBindRequest req, String remoteAddr) {
        String openid = wechatOpenidResolver.resolveOpenid(req.code());

        loginAttemptGuard.assertNotBlocked(req.phone(), remoteAddr);
        Teacher teacher = teacherMapper.selectOne(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getPhone, req.phone())
                .isNull(Teacher::getDeletedAt));
        if (teacher == null) {
            // 仅小程序绑定接口区分「未注册」：手机号是教师自填的，提示请去电脑端注册才算可行动
            loginAttemptGuard.recordFailure(req.phone(), remoteAddr);
            throw BizException.of(ErrorCode.WECHAT_PHONE_UNREGISTERED);
        }
        if (!passwordEncoder.matches(req.password(), teacher.getPasswordHash())) {
            loginAttemptGuard.recordFailure(req.phone(), remoteAddr);
            throw BizException.of(ErrorCode.LOGIN_FAILED);
        }
        loginAttemptGuard.clear(req.phone(), remoteAddr);

        if (openid.equals(teacher.getOpenid())) {
            return authService.issueSession(teacher);
        }
        Long occupied = teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getOpenid, openid)
                .ne(Teacher::getId, teacher.getId()));
        if (occupied != null && occupied > 0) {
            throw BizException.of(ErrorCode.WECHAT_OPENID_BOUND);
        }
        try {
            teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                    .eq(Teacher::getId, teacher.getId())
                    .set(Teacher::getOpenid, openid)
                    .set(Teacher::getUpdatedAt, DateTimeUtil.now()));
        } catch (DuplicateKeyException ex) {
            // 并发绑定同一 openid：uk_css_teacher_openid 冲突统一转 40904
            throw BizException.of(ErrorCode.WECHAT_OPENID_BOUND);
        }
        teacher.setOpenid(openid);
        return authService.issueSession(teacher);
    }

    /**
     * 解绑微信：清空当前教师 openid（幂等，未绑定也返回成功）。不影响已签发令牌。
     */
    @Transactional(rollbackFor = Exception.class)
    public void unbind(Long teacherId) {
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, teacherId)
                .set(Teacher::getOpenid, null)
                .set(Teacher::getUpdatedAt, DateTimeUtil.now()));
    }
}
