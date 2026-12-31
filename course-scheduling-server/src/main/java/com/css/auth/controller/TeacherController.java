package com.css.auth.controller;

import com.css.auth.dto.ChangePasswordRequest;
import com.css.auth.dto.DeleteTeacherRequest;
import com.css.auth.dto.GuideAckRequest;
import com.css.auth.dto.UpdateProfileRequest;
import com.css.auth.service.TeacherService;
import com.css.auth.vo.LoginResultVO;
import com.css.auth.vo.TeacherVO;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前教师接口（api-contract.md §2.3–§2.5）：
 * GET /api/teachers/me、PUT /api/teachers/me、POST /api/teachers/me/password（响应 = 新令牌 + 教师信息）。
 * 教师身份只取自令牌（@CurrentTeacher），请求体中的任何 teacherId 一律忽略。
 */
@RestController
@RequestMapping("/api/teachers")
public class TeacherController {

    private final TeacherService teacherService;

    public TeacherController(TeacherService teacherService) {
        this.teacherService = teacherService;
    }

    /** GET /api/teachers/me 当前教师信息。 */
    @PostMapping("/me")
    public ApiResponse<TeacherVO> me(@CurrentTeacher LoginTeacher teacher) {
        return ApiResponse.ok(teacherService.getMe(teacher.id()));
    }

    /** PUT /api/teachers/me 保存画像（保存后 profileCompleted = true）。 */
    @PostMapping("/me/profile")
    public ApiResponse<TeacherVO> updateProfile(@CurrentTeacher LoginTeacher teacher,
                                                @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(teacherService.updateProfile(teacher.id(), request));
    }

    /** POST /api/teachers/me/password 修改密码（响应 = 新令牌 + 教师信息，旧令牌立即失效）。 */
    @PostMapping("/me/password")
    public ApiResponse<LoginResultVO> changePassword(@CurrentTeacher LoginTeacher teacher,
                                                     @Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.ok(teacherService.changePassword(teacher.id(), request));
    }

    /** POST /api/teachers/me/guide-ack 标记引导已读（scene = ADMIN_CHECKLIST | WORKBENCH | MINIAPP，幂等）。 */
    @PostMapping("/me/guide-ack")
    public ApiResponse<TeacherVO> ackGuide(@CurrentTeacher LoginTeacher teacher,
                                           @Valid @RequestBody GuideAckRequest request) {
        return ApiResponse.ok(teacherService.ackGuide(teacher.id(), request));
    }

    /** DELETE /api/teachers/me 注销当前教师账号（密码校验通过即停用账号并使全部令牌失效）。 */
    @PostMapping("/me/delete")
    public ApiResponse<Void> deleteMe(@CurrentTeacher LoginTeacher teacher,
                                      @Valid @RequestBody DeleteTeacherRequest request) {
        teacherService.deleteMe(teacher.id(), request);
        return ApiResponse.ok();
    }
}
