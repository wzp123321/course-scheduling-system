package com.css.student;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学生删除保护：已有教学或账务事实的学生拒绝物理删除，空白误建档案仍可清理。
 */
class StudentDeleteProtectionApiTest extends com.css.schedule.ScheduleTestSupport {

    private void assertProtected(Teacher teacher, long studentId, String expectedData) throws Exception {
        MvcResult result = postReq(teacher.getId(), SOURCE_ADMIN,
                "/api/students/" + studentId + "/delete", "{}");
        assertCode(42201, result);
        JsonNode root = jsonOf(result);
        assertTrue(root.path("message").asText().contains("不可删除"), expectedData);
        assertNotNull(studentMapper.selectById(studentId), expectedData);
    }

    @Test
    void deleteRejectedWhenStudentHasLesson() throws Exception {
        Teacher teacher = createTeacher("删除保护老师");
        Subject chinese = chineseSubject();
        Student student = createStudent("有课次学生");
        Course course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        createPrice(student.getId(), chinese.getId(), 20000);
        Slot slot = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Lesson lesson = newLesson(teacher.getId(), student.getId(), course.getId(),
                DateTimeUtil.today(), slot, "PENDING");

        assertProtected(teacher, student.getId(), "有课次的学生应被删除保护拦截");
        assertNotNull(lessonMapper.selectById(lesson.getId()), "被拦截时课次不得被删除");
    }

    @Test
    void deleteRejectedWhenStudentHasBill() throws Exception {
        Teacher teacher = createTeacher("删除保护账单老师");
        Student student = createStudent("有账单学生");
        createCourse(teacher.getId(), student.getId(), chineseSubject().getId());
        Bill bill = createBill(teacher.getId(), student.getId(),
                MonthUtil.format(YearMonth.from(DateTimeUtil.today())), "UNPAID");

        assertProtected(teacher, student.getId(), "有收费单的学生应被删除保护拦截");
        assertNotNull(billMapper.selectById(bill.getId()), "被拦截时收费单不得被删除");
    }

    @Test
    void deleteRejectedWhenStudentIsWithdrawnEvenWithoutBusinessRows() throws Exception {
        Teacher teacher = createTeacher("删除保护退课老师");
        Student student = createStudent("退课学生", "WITHDRAWN");
        createCourse(teacher.getId(), student.getId(), chineseSubject().getId());

        assertProtected(teacher, student.getId(), "已退课学生档案应保留，不得物理删除");
    }
}
