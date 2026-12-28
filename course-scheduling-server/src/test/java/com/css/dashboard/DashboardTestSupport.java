package com.css.dashboard;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 看板测试基座：直接经已有 Mapper 造数（不依赖 W4 其它泳道新服务），每个测试方法事务回滚。
 */
@Transactional
abstract class DashboardTestSupport extends AbstractApiTest {

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired protected TeacherMapper teacherMapper;
    @Autowired protected SubjectMapper subjectMapper;
    @Autowired protected StudentMapper studentMapper;
    @Autowired protected CourseMapper courseMapper;
    @Autowired protected LessonMapper lessonMapper;
    @Autowired protected BillMapper billMapper;

    protected Teacher createTeacher(String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone("139" + String.format("%08d", PHONE_SEQ.incrementAndGet()));
        teacher.setPasswordHash("not-used-in-dashboard-tests");
        teacher.setName(name);
        teacher.setCity("");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        return teacher;
    }

    /** 种子已有语文则复用，避免唯一键冲突。 */
    protected Subject subject(String name) {
        Subject subject = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>().eq(Subject::getName, name));
        if (subject == null) {
            subject = new Subject();
            subject.setName(name);
            subject.setEnabled(true);
            subject.setSortOrder(2);
            subjectMapper.insert(subject);
        }
        return subject;
    }

    protected Student createStudent(String name, String status) {
        Student student = new Student();
        student.setName(name);
        student.setGender("UNKNOWN");
        student.setGradeCode("SENIOR_1");
        student.setStatus(status);
        studentMapper.insert(student);
        return student;
    }

    protected Course createCourse(Long teacherId, Long studentId, Long subjectId) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus("ACTIVE");
        course.setRound(1);
        courseMapper.insert(course);
        return course;
    }

    /** 直接插入课次；DEFERRED_PENDING 传 date=null 且指定 belongMonth。 */
    protected Lesson createLesson(Long teacherId, Long courseId, String status,
                                  LocalDate date, String belongMonth) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(courseMapper.selectById(courseId).getStudentId());
        lesson.setCourseId(courseId);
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

    protected Bill createBill(Long teacherId, Long studentId, String month, int total,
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

    protected String bearer(long teacherId) {
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1390000" + teacherId);
    }

    protected MvcResult getResult(long teacherId, String path, String... params) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder =
                post(path).header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin");
        for (int i = 0; i + 1 < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected JsonNode dataOf(MvcResult result) throws Exception {
        return jsonOf(result).get("data");
    }
}
