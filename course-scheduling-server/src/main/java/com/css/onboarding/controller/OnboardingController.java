package com.css.onboarding.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.onboarding.service.OnboardingService;
import com.css.onboarding.vo.OnboardingStatusVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 新教师上手清单状态接口（design.md D1 / api-contract.md §2.7）：
 * GET /api/teachers/me/onboarding，只读，教师身份只取自令牌（@CurrentTeacher）。
 */
@RestController
@RequestMapping("/api/teachers/me")
public class OnboardingController {

    private final OnboardingService onboardingService;

    public OnboardingController(OnboardingService onboardingService) {
        this.onboardingService = onboardingService;
    }

    /** GET /api/teachers/me/onboarding 当前教师上手清单四项完成态。 */
    @GetMapping("/onboarding")
    public ApiResponse<OnboardingStatusVO> onboarding(@CurrentTeacher LoginTeacher teacher) {
        return ApiResponse.ok(onboardingService.status(teacher.id()));
    }
}
