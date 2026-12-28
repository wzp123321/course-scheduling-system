package com.css.workbench;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.RefundPending;
import com.css.billing.mapper.RefundPendingMapper;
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
 * 工作台测试基座：直接经已有 Mapper 造数，不依赖其它泳道新服务；每个测试方法事务回滚。
 */
@Transactional
abstract class WorkbenchTestSupport extends AbstractApiTest {

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired protected TeacherMapper teacherMapper;
    @Autowired protected SubjectMapper subjectMapper;
    @Autowired protected StudentMapper studentMapper;
    @Autowired protected CourseMapper courseMapper;
    @Autowired protected LessonMapper lessonMapper;
    @Autowired protected RefundPendingMapper refundPendingMapper;

    protected Teacher createTeacher(String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone("139" + String.format("%08d", PHONE_SEQ.incrementAndGet()));
        teacher.setPasswordHash("not-used-in-workbench-tests");
        teacher.setName(name);
        teacher.setCity("");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        return teacher;
    }

    protected Subject subject(String name) {
        Subject subject = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>().eq(Subject::getName, name));
        if (subject == null) {
            subject = new Subject();
            subject.setName(name);
            subject.setEnabled(true);
            subject.setSortOrder(name.equals("语文") ? 1 : 2);
            subjectMapper.insert(subject);
        }
        return subject;
    }

    protected Student createStudent(String name) {
        Student student = new Student();
        student.setName(name);
        student.setGender("UNKNOWN");
        student.setGradeCode("SENIOR_1");
        student.setStatus("ACTIVE");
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

    /** 直接插入课次：可指定状态、暂停标记、时段开始时间、归属月份。 */
    protected Lesson createLesson(Long teacherId, Long courseId, String status, LocalDate date,
                                  boolean paused, LocalTime start, String belongMonth) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(courseMapper.selectById(courseId).getStudentId());
        lesson.setCourseId(courseId);
        lesson.setLessonDate(date);
        lesson.setSlotId(null);
        lesson.setSlotName("上午");
        lesson.setSlotStart(start == null ? LocalTime.of(9, 0) : start);
        lesson.setSlotEnd(lesson.getSlotStart().plusHours(2));
        lesson.setPlannedMinutes(120);
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(status);
        lesson.setBillId(null);
        lesson.setOriginType("NEW");
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(paused);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth(belongMonth);
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        return lesson;
    }

    protected RefundPending createRefundPending(Long teacherId, Long studentId, Long sourceLessonId,
                                                String sourceMonth, String status) {
        RefundPending pending = new RefundPending();
        pending.setTeacherId(teacherId);
        pending.setStudentId(studentId);
        pending.setSourceLessonId(sourceLessonId);
        pending.setSourceMonth(sourceMonth);
        pending.setAmount(15000);
        pending.setStatus(status);
        pending.setRemark("");
        pending.setProcessedAt(null);
        refundPendingMapper.insert(pending);
        return pending;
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
