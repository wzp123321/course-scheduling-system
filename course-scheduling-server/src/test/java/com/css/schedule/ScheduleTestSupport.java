package com.css.schedule;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 排课测试公共基座：直接经 Mapper 造数（不依赖 student/billing 服务），
 * 提供 MockMvc 请求、JSON 解析与变更体组装辅助；每个测试方法在事务内执行并回滚。
 * <p>注意与 {@code LessonTestSupport} 的差异：本类为 public 且位于 schedule 包，
 * 以支持排课包内多个测试类复用（不能跨包直接使用 package-private 的 LessonTestSupport）。</p>
 */
@Transactional
public abstract class ScheduleTestSupport extends AbstractApiTest {

    protected static final String SOURCE_WORKBENCH = "web-workbench";
    protected static final String SOURCE_ADMIN = "web-admin";

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired protected TeacherMapper teacherMapper;
    @Autowired protected SubjectMapper subjectMapper;
    @Autowired protected StudentMapper studentMapper;
    @Autowired protected CourseMapper courseMapper;
    @Autowired protected StudentPriceMapper studentPriceMapper;
    @Autowired protected SlotMapper slotMapper;
    @Autowired protected LessonMapper lessonMapper;
    @Autowired protected BillMapper billMapper;

    // ------------------------------------------------------------------ 造数

    protected Teacher createTeacher(String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone("138" + String.format("%08d", PHONE_SEQ.incrementAndGet()));
        teacher.setPasswordHash("not-used-in-schedule-tests");
        teacher.setName(name);
        teacher.setCity("");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        return teacher;
    }

    protected Subject chineseSubject() {
        Subject subject = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>().eq(Subject::getName, "语文"));
        if (subject == null) {
            subject = createSubject("语文", 1);
        }
        return subject;
    }

    protected Subject createSubject(String name, int sortOrder) {
        return createSubject(name, sortOrder, true);
    }

    protected Subject createSubject(String name, int sortOrder, boolean enabled) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(enabled);
        subject.setSortOrder(sortOrder);
        subjectMapper.insert(subject);
        return subject;
    }

    protected Student createStudent(String name) {
        return createStudent(name, "ACTIVE");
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

    protected Course createCourse(long teacherId, long studentId, long subjectId) {
        return createCourse(teacherId, studentId, subjectId, "ACTIVE");
    }

    protected Course createCourse(long teacherId, long studentId, long subjectId, String status) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus(status);
        course.setRound(1);
        courseMapper.insert(course);
        return course;
    }

    protected StudentPrice createPrice(long studentId, long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return price;
    }

    protected Slot createSlot(long teacherId, String name, LocalTime start, LocalTime end, int sortOrder) {
        Slot slot = new Slot();
        slot.setTeacherId(teacherId);
        slot.setName(name);
        slot.setStartTime(start);
        slot.setEndTime(end);
        slot.setSortOrder(sortOrder);
        slotMapper.insert(slot);
        return slot;
    }

    protected Bill createBill(long teacherId, long studentId, String month, String status) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(month);
        bill.setTotalAmount(20000);
        bill.setStatus(status);
        bill.setRemark("");
        billMapper.insert(bill);
        return bill;
    }

    protected Lesson newLesson(long teacherId, long studentId, long courseId, LocalDate date, Slot slot,
                               String status) {
        return newLesson(teacherId, studentId, courseId, date, slot, status, null, null);
    }

    protected Lesson newLesson(long teacherId, long studentId, long courseId, LocalDate date, Slot slot,
                               String status, Long billId, String belongMonthOverride) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(studentId);
        lesson.setCourseId(courseId);
        lesson.setLessonDate(date);
        if (slot != null) {
            lesson.setSlotId(slot.getId());
            lesson.setSlotName(slot.getName());
            lesson.setSlotStart(slot.getStartTime());
            lesson.setSlotEnd(slot.getEndTime());
            lesson.setPlannedMinutes((int) Duration.between(slot.getStartTime(), slot.getEndTime()).toMinutes());
        } else {
            lesson.setSlotId(null);
            lesson.setSlotName("晚辅");
            lesson.setSlotStart(LocalTime.of(19, 0));
            lesson.setSlotEnd(LocalTime.of(21, 0));
            lesson.setPlannedMinutes(120);
        }
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(status);
        lesson.setBillId(billId);
        lesson.setOriginType("NEW");
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        if (belongMonthOverride != null) {
            lesson.setBelongMonth(belongMonthOverride);
        } else if (date != null) {
            lesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        } else {
            lesson.setBelongMonth(MonthUtil.format(YearMonth.now()));
        }
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        return lesson;
    }

    // ------------------------------------------------------------------ 请求体组装

    /** 允许 null 值的有序 Map，便于拼装可空字段的请求体。 */
    protected Map<String, Object> map(Object... keyValues) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            body.put((String) keyValues[i], keyValues[i + 1]);
        }
        return body;
    }

    protected Map<String, Object> addChange(String clientId, long studentId, LocalDate date, long slotId) {
        return map("clientId", clientId, "type", "ADD", "studentId", studentId,
                "date", date.toString(), "slotId", slotId);
    }

    protected Map<String, Object> moveChange(String clientId, long lessonId, LocalDate toDate, long toSlotId) {
        return map("clientId", clientId, "type", "MOVE", "lessonId", lessonId,
                "toDate", toDate.toString(), "toSlotId", toSlotId);
    }

    protected Map<String, Object> removeChange(String clientId, long lessonId) {
        return map("clientId", clientId, "type", "REMOVE", "lessonId", lessonId);
    }

    protected Map<String, Object> updateChange(String clientId, long lessonId, Long studentId,
                                               LocalDate date, Long slotId) {
        Map<String, Object> body = map("clientId", clientId, "type", "UPDATE", "lessonId", lessonId);
        if (studentId != null) {
            body.put("studentId", studentId);
        }
        if (date != null) {
            body.put("date", date.toString());
        }
        if (slotId != null) {
            body.put("slotId", slotId);
        }
        return body;
    }

    protected Map<String, Object> deferMakeupChange(String clientId, long originLessonId, LocalDate date,
                                                    long slotId) {
        return map("clientId", clientId, "type", "DEFER_MAKEUP", "originLessonId", originLessonId,
                "date", date.toString(), "slotId", slotId);
    }

    protected MvcResult save(long teacherId, long subjectId, String month, List<Map<String, Object>> changes)
            throws Exception {
        Map<String, Object> body = map("subjectId", subjectId, "month", month, "changes", changes);
        return postReq(teacherId, "/api/schedule/save", objectMapper.writeValueAsString(body));
    }

    // ------------------------------------------------------------------ HTTP/断言辅助

    protected String bearer(long teacherId) {
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1380000" + teacherId);
    }

    protected MvcResult getReq(long teacherId, String path, String... queryParams) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", "web-admin");
        for (int i = 0; i + 1 < queryParams.length; i += 2) {
            builder.param(queryParams[i], queryParams[i + 1]);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected MvcResult postReq(long teacherId, String path, String json) throws Exception {
        return postReq(teacherId, SOURCE_WORKBENCH, path, json);
    }

    protected MvcResult postReq(long teacherId, String sourceClient, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", sourceClient);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.getBytes(StandardCharsets.UTF_8));
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected MvcResult postWithoutSource(long teacherId, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId));
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.getBytes(StandardCharsets.UTF_8));
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected JsonNode dataOf(MvcResult result) throws Exception {
        return jsonOf(result).get("data");
    }

    protected int codeOf(MvcResult result) throws Exception {
        return jsonOf(result).path("code").asInt();
    }

    protected void assertCode(int expected, MvcResult result) throws Exception {
        assertEquals(expected, codeOf(result),
                "响应 code 不符: " + result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected void assertOk(MvcResult result) throws Exception {
        assertCode(0, result);
    }

    protected Lesson reload(long lessonId) {
        return lessonMapper.selectById(lessonId);
    }

    protected long lessonCountOf(long teacherId) {
        Long count = lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId));
        return count == null ? 0 : count;
    }
}
