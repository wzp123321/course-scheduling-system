package com.css.onboarding.vo;

/**
 * 新教师上手清单四项完成态（api-contract.md §2.7 / design.md D1）：
 * 服务端只读计算，不存进度。
 *
 * @param hasStudent         当前教师存在任意 css_course 行（学生经 course 归属教师）
 * @param hasLesson          当前教师存在任意课次（不限月份、不限状态）
 * @param hasCompletedLesson 当前教师存在状态为「已完成/部分上课」的课次（LessonQuery.TAUGHT）
 * @param hasPaidBill        当前教师存在已收收费单（BillStatus.PAID）
 */
public record OnboardingStatusVO(
        boolean hasStudent,
        boolean hasLesson,
        boolean hasCompletedLesson,
        boolean hasPaidBill
) {
}
