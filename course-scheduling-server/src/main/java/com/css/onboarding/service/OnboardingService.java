package com.css.onboarding.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.common.enums.BillStatus;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.onboarding.vo.OnboardingStatusVO;
import com.css.student.entity.Course;
import com.css.student.mapper.CourseMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 新教师上手清单完成态（design.md D1 / api-contract.md §2.7）：纯只读存在性计数，不写任何表。
 * 教师作用域一律取当前教师 ID（只来自 JWT）。
 */
@Service
public class OnboardingService {

    private final CourseMapper courseMapper;
    private final LessonMapper lessonMapper;
    private final BillMapper billMapper;

    public OnboardingService(CourseMapper courseMapper, LessonMapper lessonMapper, BillMapper billMapper) {
        this.courseMapper = courseMapper;
        this.lessonMapper = lessonMapper;
        this.billMapper = billMapper;
    }

    /**
     * 当前教师四项完成态：
     * hasStudent = 存在任意 css_course 行（css_student 无 teacher_id，学生经 course 归属教师）；
     * hasLesson = 存在任意课次；
     * hasCompletedLesson = 存在状态属 LessonQuery.TAUGHT（已完成/部分上课）的课次；
     * hasPaidBill = 存在状态为 BillStatus.PAID 的收费单。
     */
    @Transactional(readOnly = true)
    public OnboardingStatusVO status(Long teacherId) {
        boolean hasStudent = exists(courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)));
        boolean hasLesson = exists(lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)));
        boolean hasCompletedLesson = exists(lessonMapper.selectCount(
                LessonQuery.taught(new LambdaQueryWrapper<Lesson>().eq(Lesson::getTeacherId, teacherId))));
        boolean hasPaidBill = exists(billMapper.selectCount(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, BillStatus.PAID.getCode())));
        return new OnboardingStatusVO(hasStudent, hasLesson, hasCompletedLesson, hasPaidBill);
    }

    private static boolean exists(Long count) {
        return count != null && count > 0;
    }
}
