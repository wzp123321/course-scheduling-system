package com.css.workbench;

import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作台待办范围扩展：历史遗留待上课、顺延待补与停课待复课均进入待办统计。
 */
class WorkbenchTodoScopeApiTest extends WorkbenchTestSupport {

    @Test
    void overviewCountsLegacyDeferredAndPausedScopesPerTeacher() throws Exception {
        Teacher teacher = createTeacher("待办范围老师");
        Teacher other = createTeacher("待办范围其他老师");
        var subject = subject("语文");
        Student student = createStudent("待办学生");
        Course course = createCourse(teacher.getId(), student.getId(), subject.getId());
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        LocalDate legacyDate = current.minusMonths(2).atDay(5);

        createLesson(teacher.getId(), course.getId(), "PENDING", legacyDate, false,
                null, MonthUtil.format(YearMonth.from(legacyDate)));
        createLesson(teacher.getId(), course.getId(), "DEFERRED_PENDING", null, false,
                null, MonthUtil.format(current.minusMonths(1)));

        Student paused = createStudent("停课学生");
        Course pausedCourse = createCourse(teacher.getId(), paused.getId(), subject.getId());
        paused.setStatus("PAUSED");
        studentMapper.updateById(paused);
        createLesson(teacher.getId(), pausedCourse.getId(), "PENDING", current.atDay(10), true,
                null, MonthUtil.format(current));

        Student otherStudent = createStudent("其他老师学生");
        Course otherCourse = createCourse(other.getId(), otherStudent.getId(), subject.getId());
        createLesson(other.getId(), otherCourse.getId(), "PENDING", legacyDate, false,
                null, MonthUtil.format(YearMonth.from(legacyDate)));

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/overview"));
        JsonNode stats = data.path("stats");
        assertEquals(1, stats.path("legacyPendingCount").asInt());
        assertEquals(1, stats.path("deferredPendingCount").asInt());
        assertEquals(1, stats.path("pausedStudentCount").asInt());
        assertTrue(stats.path("missedCount").asInt() >= 0);
    }
}
