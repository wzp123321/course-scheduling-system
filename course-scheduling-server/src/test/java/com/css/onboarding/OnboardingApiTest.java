package com.css.onboarding;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 新教师上手清单状态接口测试（tasks.md 1.3 / api-contract.md §2.7）：
 * GET /api/teachers/me/onboarding 四布尔为空库全 false、逐项置真、教师间数据不串。
 * 每个测试方法在事务内执行并回滚。
 */
@Transactional
class OnboardingApiTest extends AbstractApiTest {

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired
    private TeacherMapper teacherMapper;
    @Autowired
    private SubjectMapper subjectMapper;
    @Autowired
    private StudentMapper studentMapper;
    @Autowired
    private CourseMapper courseMapper;
    @Autowired
    private LessonMapper lessonMapper;
    @Autowired
    private BillMapper billMapper;

    @Test
    void emptyLibraryReturnsAllFourFalse() throws Exception {
        Teacher teacher = createTeacher("空库老师");
        JsonNode data = getOnboarding(teacher);

        assertStatus(data, false, false, false, false);
        // 四个字段均以布尔类型返回（非 null / 非缺省）
        for (String field : new String[]{"hasStudent", "hasLesson", "hasCompletedLesson", "hasPaidBill"}) {
            assertTrue(data.has(field), "缺字段: " + field);
            assertTrue(data.get(field).isBoolean(), "字段应为布尔: " + field);
        }
    }

    @Test
    void eachItemTurnsTrueIncrementallyAndDoesNotLeakAcrossTeachers() throws Exception {
        Teacher teacherA = createTeacher("教师A");
        Teacher teacherB = createTeacher("教师B");
        Subject subject = createSubject("测试学科A");
        Student student = createStudent("学生甲");

        // 仅学生档案（未建课程）：css_student 无 teacher_id，不归属任何教师
        assertStatus(getOnboarding(teacherA), false, false, false, false);

        // 建课程 → hasStudent 置真（经 css_course.teacher_id 归属）
        Course course = createCourse(teacherA.getId(), student.getId(), subject.getId());
        assertStatus(getOnboarding(teacherA), true, false, false, false);
        assertStatus(getOnboarding(teacherB), false, false, false, false);

        // 排一节待上课课次 → hasLesson 置真，hasCompletedLesson 仍 false
        createLesson(teacherA.getId(), course, "PENDING", LocalDate.of(2026, 12, 1), "2026-12");
        assertStatus(getOnboarding(teacherA), true, true, false, false);

        // 未收收费单 → hasPaidBill 仍 false
        createBill(teacherA.getId(), student.getId(), "2026-12", 20000, "UNPAID", null);
        assertStatus(getOnboarding(teacherA), true, true, false, false);

        // 已收收费单 → hasPaidBill 置真
        createBill(teacherA.getId(), student.getId(), "2027-01", 20000, "PAID", LocalDate.of(2027, 1, 5));
        assertStatus(getOnboarding(teacherA), true, true, false, true);

        // 死记录（请假）不算已完成
        createLesson(teacherA.getId(), course, "LEAVE", LocalDate.of(2026, 12, 2), "2026-12");
        assertStatus(getOnboarding(teacherA), true, true, false, true);

        // 已完成 → hasCompletedLesson 置真
        createLesson(teacherA.getId(), course, "COMPLETED", LocalDate.of(2026, 12, 3), "2026-12");
        assertStatus(getOnboarding(teacherA), true, true, true, true);

        // 教师 B 全程不受教师 A 数据影响
        assertStatus(getOnboarding(teacherB), false, false, false, false);
    }

    @Test
    void partialLessonCountsAsCompletedAndOtherTeachersDataIsIsolated() throws Exception {
        Teacher teacherC = createTeacher("教师C");
        Teacher teacherD = createTeacher("教师D");
        Subject subjectC = createSubject("测试学科C");
        Student studentC = createStudent("学生乙");
        Course courseC = createCourse(teacherC.getId(), studentC.getId(), subjectC.getId());

        // 部分上课（PARTIAL）属 LessonQuery.TAUGHT 口径 → hasCompletedLesson 置真
        createLesson(teacherC.getId(), courseC, "PARTIAL", LocalDate.of(2026, 12, 4), "2026-12");
        assertStatus(getOnboarding(teacherC), true, true, true, false);
        assertStatus(getOnboarding(teacherD), false, false, false, false);

        // D 自己建课程 + 作废课次（CANCELLED）：hasLesson 真，hasCompletedLesson 假
        Subject subjectD = createSubject("测试学科D");
        Student studentD = createStudent("学生丙");
        Course courseD = createCourse(teacherD.getId(), studentD.getId(), subjectD.getId());
        createLesson(teacherD.getId(), courseD, "CANCELLED", LocalDate.of(2026, 12, 5), "2026-12");
        assertStatus(getOnboarding(teacherD), true, true, false, false);

        // C 的状态不受 D 新增数据影响
        assertStatus(getOnboarding(teacherC), true, true, true, false);
    }

    // ------------------------------------------------------------------ 辅助

    private Teacher createTeacher(String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone("137" + String.format("%08d", PHONE_SEQ.incrementAndGet()));
        teacher.setPasswordHash("not-used-in-onboarding-tests");
        teacher.setName(name);
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        return teacher;
    }

    private Subject createSubject(String name) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(true);
        subject.setSortOrder(1);
        subjectMapper.insert(subject);
        return subject;
    }

    private Student createStudent(String name) {
        Student student = new Student();
        student.setName(name);
        student.setGender("UNKNOWN");
        student.setGradeCode("SENIOR_1");
        student.setStatus("ACTIVE");
        studentMapper.insert(student);
        return student;
    }

    private Course createCourse(Long teacherId, Long studentId, Long subjectId) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus("ACTIVE");
        course.setRound(1);
        courseMapper.insert(course);
        return course;
    }

    private Lesson createLesson(Long teacherId, Course course, String status,
                                LocalDate date, String belongMonth) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(course.getStudentId());
        lesson.setCourseId(course.getId());
        lesson.setLessonDate(date);
        lesson.setSlotId(null);
        lesson.setSlotName("上午");
        lesson.setSlotStart(LocalTime.of(9, 0));
        lesson.setSlotEnd(LocalTime.of(10, 30));
        lesson.setPlannedMinutes(90);
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(status);
        lesson.setBillId(null);
        lesson.setOriginType("NEW");
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth(belongMonth);
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        return lesson;
    }

    private Bill createBill(Long teacherId, Long studentId, String month, int total,
                            String status, LocalDate paidDate) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(month);
        bill.setTotalAmount(total);
        bill.setStatus(status);
        bill.setPaidDate(paidDate);
        bill.setRemark("");
        billMapper.insert(bill);
        return bill;
    }

    private JsonNode getOnboarding(Teacher teacher) throws Exception {
        String token = jwtTokenProvider.generate(teacher.getId(), teacher.getPhone());
        MvcResult result = mockMvc.perform(get("/api/teachers/me/onboarding")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }

    private void assertStatus(JsonNode data, boolean hasStudent, boolean hasLesson,
                              boolean hasCompletedLesson, boolean hasPaidBill) {
        assertEquals(hasStudent, data.path("hasStudent").asBoolean(), "hasStudent");
        assertEquals(hasLesson, data.path("hasLesson").asBoolean(), "hasLesson");
        assertEquals(hasCompletedLesson, data.path("hasCompletedLesson").asBoolean(), "hasCompletedLesson");
        assertEquals(hasPaidBill, data.path("hasPaidBill").asBoolean(), "hasPaidBill");
    }
}
