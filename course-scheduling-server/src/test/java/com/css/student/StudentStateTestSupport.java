package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.mapper.RefundItemMapper;
import com.css.billing.mapper.RefundMapper;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.log.entity.OperationLog;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.support.AbstractApiTest;
import com.css.support.TestAuthFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学生状态机测试公共基座（tasks 3.3 / 6.8）：直接经 Mapper 造数，
 * 提供 MockMvc 请求与操作记录断言辅助。每个测试方法在事务内执行并回滚。
 */
abstract class StudentStateTestSupport extends AbstractApiTest {

    protected static final long TEACHER_A = 301L;
    protected static final long TEACHER_B = 302L;
    protected static final long MISSING_ID = 999999L;
    protected static final String SOURCE = "web-admin";

    @Autowired protected StudentMapper studentMapper;
    @Autowired protected StudentPriceMapper studentPriceMapper;
    @Autowired protected CourseMapper courseMapper;
    @Autowired protected LessonMapper lessonMapper;
    @Autowired protected BillMapper billMapper;
    @Autowired protected BillItemMapper billItemMapper;
    @Autowired protected BillDeductionMapper billDeductionMapper;
    @Autowired protected RefundMapper refundMapper;
    @Autowired protected RefundItemMapper refundItemMapper;
    @Autowired protected RefundPendingMapper refundPendingMapper;
    @Autowired protected OperationLogMapper operationLogMapper;
    @Autowired protected AttachmentMapper attachmentMapper;
    @Autowired protected SubjectMapper subjectMapper;
    @Autowired protected TeacherMapper teacherMapper;

    // ------------------------------------------------------------------ 造数

    protected long chineseId() {
        Subject subject = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>().eq(Subject::getName, "语文"));
        assertNotNull(subject, "V2 种子应存在语文");
        return subject.getId();
    }

    protected Subject seedSubject(String name, boolean enabled, int sortOrder) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(enabled);
        subject.setSortOrder(sortOrder);
        subjectMapper.insert(subject);
        assertNotNull(subject.getId());
        return subject;
    }

    protected Student createStudentDirect(String name, String status) {
        Student student = new Student();
        student.setName(name);
        student.setGender("");
        student.setGradeCode("SENIOR_1");
        student.setAddress("");
        student.setParentName("");
        student.setParentPhone("");
        student.setSchool("");
        student.setRemark("");
        student.setStatus(status);
        studentMapper.insert(student);
        assertNotNull(student.getId());
        return student;
    }

    protected Course createCourseDirect(long teacherId, long studentId, long subjectId, String status, int round) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus(status);
        course.setRound(round);
        courseMapper.insert(course);
        assertNotNull(course.getId());
        return course;
    }

    protected StudentPrice createPriceDirect(long studentId, long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return price;
    }

    /** 学生 + 单学科 round=1 课程 + 单价。 */
    protected Student createStudentWithCourse(long teacherId, String name, String status,
                                              long subjectId, int unitPrice) {
        Student student = createStudentDirect(name, status);
        createCourseDirect(teacherId, student.getId(), subjectId, "ACTIVE", 1);
        createPriceDirect(student.getId(), subjectId, unitPrice);
        return student;
    }

    protected Course courseOf(long studentId, long subjectId) {
        return courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .eq(Course::getSubjectId, subjectId)
                .orderByDesc(Course::getRound)
                .last("LIMIT 1"));
    }

    protected Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                  LocalDate date, String belongMonth) {
        return insertLesson(teacherId, studentId, courseId, status, false, date, belongMonth, null, null, 0);
    }

    protected Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                  boolean pausedPending, LocalDate date, String belongMonth) {
        return insertLesson(teacherId, studentId, courseId, status, pausedPending, date, belongMonth,
                null, null, 0);
    }

    protected Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                  LocalDate date, String belongMonth, Long billId) {
        return insertLesson(teacherId, studentId, courseId, status, false, date, belongMonth,
                billId, null, 0);
    }

    protected Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                  boolean pausedPending, LocalDate date, String belongMonth, Long billId) {
        return insertLesson(teacherId, studentId, courseId, status, pausedPending, date, belongMonth,
                billId, null, 0);
    }

    /**
     * 直接插入课次（90/120 分钟时段，按状态补齐实上时长/折价字段）。
     *
     * @param belongMonth 归属月份（DEFERRED_PENDING 无日期时必须指定）
     */
    protected Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                  boolean pausedPending, LocalDate date, String belongMonth,
                                  Long billId, String deductionState, int deductionAmount) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(studentId);
        lesson.setCourseId(courseId);
        lesson.setLessonDate(date);
        lesson.setSlotId(null);
        lesson.setSlotName("晚辅");
        lesson.setSlotStart(LocalTime.of(19, 0));
        lesson.setSlotEnd(LocalTime.of(21, 0));
        lesson.setPlannedMinutes(120);
        if ("COMPLETED".equals(status)) {
            lesson.setActualMinutes(120);
            lesson.setShortMinutes(0);
        } else if ("PARTIAL".equals(status)) {
            lesson.setActualMinutes(40);
            lesson.setShortMinutes(80);
        } else {
            lesson.setActualMinutes(null);
            lesson.setShortMinutes(0);
        }
        lesson.setStatus(status);
        lesson.setBillId(billId);
        lesson.setOriginType("NEW");
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(pausedPending);
        lesson.setDeductionState(deductionState);
        lesson.setDeductionAmount(deductionAmount);
        lesson.setBelongMonth(belongMonth);
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        assertNotNull(lesson.getId());
        return lesson;
    }

    protected Bill createBill(long teacherId, long studentId, String month, int totalAmount, String status) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(month);
        bill.setTotalAmount(totalAmount);
        bill.setStatus(status);
        bill.setPaidDate(null);
        bill.setRemark("");
        billMapper.insert(bill);
        assertNotNull(bill.getId());
        return bill;
    }

    protected BillItem createBillItem(long billId, long subjectId, String itemType, String sourceMonth,
                                      int lessonCount, int unitPrice) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(subjectId);
        item.setItemType(itemType);
        item.setSourceMonth(sourceMonth);
        item.setLessonCount(lessonCount);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(lessonCount * unitPrice);
        billItemMapper.insert(item);
        assertNotNull(item.getId());
        return item;
    }

    protected BillDeduction createBillDeduction(long billId, long lessonId, long studentId, long subjectId,
                                               int amount, String month) {
        BillDeduction deduction = new BillDeduction();
        deduction.setBillId(billId);
        deduction.setLessonId(lessonId);
        deduction.setStudentId(studentId);
        deduction.setSubjectId(subjectId);
        deduction.setSourceMonth(month);
        deduction.setShortMinutes(80);
        deduction.setPlannedMinutes(120);
        deduction.setDeductionAmount(amount);
        billDeductionMapper.insert(deduction);
        return deduction;
    }

    protected Attachment createAttachment(long teacherId, String url) {
        Attachment attachment = new Attachment();
        attachment.setTeacherId(teacherId);
        attachment.setLogId(null);
        attachment.setUrl(url);
        attachment.setOriginalName("img.png");
        attachment.setContentType("image/png");
        attachment.setSizeBytes(100L);
        attachmentMapper.insert(attachment);
        assertNotNull(attachment.getId());
        return attachment;
    }

    // ------------------------------------------------------------------ HTTP 辅助

    protected String bearer(long teacherId) {
        TestAuthFixtures.ensureTeacher(teacherMapper, teacherId);
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1370000" + teacherId);
    }

    protected MvcResult postJson(long teacherId, String path, Object body, String sourceClient) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId));
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        }
        if (sourceClient != null) {
            builder.header("X-Source-Client", sourceClient);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected MvcResult postAction(long teacherId, long studentId, String action, Object body) throws Exception {
        return postJson(teacherId, "/api/students/" + studentId + "/" + action, body, SOURCE);
    }

    protected JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected JsonNode dataOf(MvcResult result) throws Exception {
        JsonNode root = jsonOf(result);
        assertEquals(0, root.get("code").asInt(), "响应应成功: " + root);
        return root.get("data");
    }

    protected int codeOf(MvcResult result) throws Exception {
        return jsonOf(result).path("code").asInt();
    }

    protected void assertCode(int expected, MvcResult result) throws Exception {
        assertEquals(expected, codeOf(result),
                "响应 code 不符: " + result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected List<String> propertyNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    // ------------------------------------------------------------------ 操作记录辅助

    protected List<OperationLog> logsOfStudent(long studentId) {
        return operationLogMapper.selectList(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getStudentId, studentId)
                .orderByAsc(OperationLog::getId));
    }

    protected List<OperationLog> logsOfObject(String objectType, long objectId) {
        return operationLogMapper.selectList(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getObjectType, objectType)
                .eq(OperationLog::getObjectId, objectId)
                .orderByAsc(OperationLog::getId));
    }

    protected List<OperationLog> logsOfObjectAction(String objectType, long objectId, String action) {
        List<OperationLog> matched = new ArrayList<>();
        for (OperationLog log : logsOfObject(objectType, objectId)) {
            if (action.equals(log.getAction())) {
                matched.add(log);
            }
        }
        return matched;
    }

    protected OperationLog singleStudentLog(long studentId, String action) {
        List<OperationLog> matched = new ArrayList<>();
        for (OperationLog log : logsOfStudent(studentId)) {
            if ("STUDENT".equals(log.getObjectType()) && action.equals(log.getAction())) {
                matched.add(log);
            }
        }
        assertEquals(1, matched.size(), "期望学生 " + studentId + " 恰有 1 条 " + action + " 主记录，实际 " + matched.size());
        return matched.get(0);
    }

    protected List<Long> attachmentIdsOfLog(long logId) {
        return attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                        .eq(Attachment::getLogId, logId)
                        .orderByAsc(Attachment::getId))
                .stream().map(Attachment::getId).toList();
    }
}
