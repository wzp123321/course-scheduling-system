package com.css.billing;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.entity.RefundPending;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.mapper.RefundItemMapper;
import com.css.billing.mapper.RefundMapper;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.log.vo.OperationLogRow;
import com.css.common.util.DateTimeUtil;
import com.css.support.TestAuthFixtures;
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
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * billing 包测试共享的造数/断言工具（仅测试使用）。
 */
public abstract class BillingTestSupport extends AbstractApiTest {

    protected static final String SOURCE = "web-admin";
    protected static final String SOURCE_WORKBENCH = "web-workbench";

    @Autowired protected TeacherMapper teacherMapper;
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

    // ------------------------------------------------------------------ 造数

    protected Teacher createTeacher(String phone, String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash("$2a$10$testpasswordhashtestpasswordhashtestpasswordhashtestpasswo");
        teacher.setName(name);
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        assertNotNull(teacher.getId());
        return teacher;
    }

    /** 建档：学生 + 语文课程（subjectId=1）+ 语文单价。 */
    protected Student createStudent(Long teacherId, String name, int unitPrice) {
        Student student = new Student();
        student.setName(name);
        student.setGender("UNKNOWN");
        student.setGradeCode("SENIOR_1");
        student.setStatus("ACTIVE");
        studentMapper.insert(student);
        assertNotNull(student.getId());
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(student.getId());
        course.setSubjectId(1L);
        course.setStatus("ACTIVE");
        course.setRound(1);
        courseMapper.insert(course);
        StudentPrice price = new StudentPrice();
        price.setStudentId(student.getId());
        price.setSubjectId(1L);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return student;
    }

    /** 新增学科（第一张账单测试新增行用当前价；种子仅有语文）。 */
    protected Subject createSubject(String name) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(true);
        subject.setSortOrder(2);
        subjectMapper.insert(subject);
        assertNotNull(subject.getId());
        return subject;
    }

    /** 为学生追加某学科课程与单价。 */
    protected Course addCourseWithPrice(Long teacherId, Student student, Long subjectId, int unitPrice) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(student.getId());
        course.setSubjectId(subjectId);
        course.setStatus("ACTIVE");
        course.setRound(1);
        courseMapper.insert(course);
        StudentPrice price = new StudentPrice();
        price.setStudentId(student.getId());
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return course;
    }

    protected Course firstCourse(Long studentId) {
        return courseMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .orderByAsc(Course::getId)).get(0);
    }

    /** 新建活课次（默认 PENDING，未计费）。 */
    protected Lesson createLesson(Long teacherId, Student student, String month, LocalDate date, String status) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(student.getId());
        lesson.setCourseId(firstCourse(student.getId()).getId());
        lesson.setLessonDate(date);
        lesson.setSlotId(1L);
        lesson.setSlotName("上午");
        lesson.setSlotStart(java.time.LocalTime.of(9, 0));
        lesson.setSlotEnd(java.time.LocalTime.of(10, 30));
        lesson.setPlannedMinutes(90);
        lesson.setStatus(status);
        lesson.setBillId(null);
        lesson.setOriginType("NEW");
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setShortMinutes(0);
        lesson.setBelongMonth(month);
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        assertNotNull(lesson.getId());
        return lesson;
    }

    /** 新建 PARTIAL 课次并带待入账折价（deductionState=PENDING）。 */
    protected Lesson createPartialLesson(Long teacherId, Student student, String month, LocalDate date, int deductionAmount) {
        Lesson lesson = createLesson(teacherId, student, month, date, "PARTIAL");
        lesson.setActualMinutes(30);
        lesson.setShortMinutes(60);
        lesson.setDeductionState("PENDING");
        lesson.setDeductionAmount(deductionAmount);
        lessonMapper.updateById(lesson);
        return lesson;
    }

    protected Bill createBill(Long teacherId, Student student, String month, int total, String status, LocalDate paidDate) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(student.getId());
        bill.setMonth(month);
        bill.setTotalAmount(total);
        bill.setStatus(status);
        bill.setPaidDate(paidDate);
        bill.setRemark("");
        billMapper.insert(bill);
        assertNotNull(bill.getId());
        return bill;
    }

    protected BillItem createBillItem(Long billId, int unitPrice, int lessonCount, String itemType, String sourceMonth) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(1L);
        item.setItemType(itemType);
        item.setSourceMonth(sourceMonth);
        item.setLessonCount(lessonCount);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(unitPrice * lessonCount);
        billItemMapper.insert(item);
        return item;
    }

    protected BillDeduction createBillDeduction(Long billId, Long lessonId, Long studentId, int amount, String month) {
        BillDeduction deduction = new BillDeduction();
        deduction.setBillId(billId);
        deduction.setLessonId(lessonId);
        deduction.setStudentId(studentId);
        deduction.setSubjectId(1L);
        deduction.setSourceMonth(month);
        deduction.setShortMinutes(60);
        deduction.setPlannedMinutes(90);
        deduction.setDeductionAmount(amount);
        billDeductionMapper.insert(deduction);
        return deduction;
    }

    protected Refund createRefund(Long teacherId, Student student, Bill bill, int amount, String status, LocalDate refundDate) {
        Refund refund = new Refund();
        refund.setTeacherId(teacherId);
        refund.setStudentId(student.getId());
        refund.setBillId(bill.getId());
        refund.setTotalAmount(amount);
        refund.setStatus(status);
        refund.setRefundDate(refundDate);
        refund.setRemark("系统摘要");
        refundMapper.insert(refund);
        RefundItem item = new RefundItem();
        item.setRefundId(refund.getId());
        item.setSubjectId(1L);
        item.setLessonCount(2);
        item.setUnitPrice(amount / 2);
        item.setSubtotal(amount);
        refundItemMapper.insert(item);
        return refund;
    }

    protected RefundPending createRefundPending(Long teacherId, Student student, Lesson lesson, String status) {
        RefundPending pending = new RefundPending();
        pending.setTeacherId(teacherId);
        pending.setStudentId(student.getId());
        pending.setSourceLessonId(lesson.getId());
        pending.setSourceMonth(lesson.getBelongMonth());
        pending.setAmount(lesson.getDeductionAmount());
        pending.setStatus(status);
        pending.setRemark("");
        pending.setProcessedAt(null);
        refundPendingMapper.insert(pending);
        return pending;
    }

    protected Long createAttachment(Long teacherId, String url) {
        Attachment attachment = new Attachment();
        attachment.setTeacherId(teacherId);
        attachment.setLogId(null);
        attachment.setUrl(url);
        attachment.setOriginalName("img.png");
        attachment.setContentType("image/png");
        attachment.setSizeBytes(100L);
        attachment.setCreatedAt(DateTimeUtil.now().withNano(0));
        attachmentMapper.insert(attachment);
        assertNotNull(attachment.getId());
        return attachment.getId();
    }

    // ------------------------------------------------------------------ HTTP/断言

    protected String bearer(long teacherId) {
        TestAuthFixtures.ensureTeacher(teacherMapper, teacherId);
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1370000" + teacherId);
    }

    protected JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected MvcResult postJson(long teacherId, String path, Object body, String sourceClient) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        if (sourceClient != null) {
            builder.header("X-Source-Client", sourceClient);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected MvcResult getJson(long teacherId, String path, String... params) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", "web-admin");
        for (int i = 0; i + 1 < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    protected List<OperationLogRow> logs(Long teacherId, Long studentId, OperationObjectType type, Long objectId) {
        return operationLogMapper.selectRows(teacherId, studentId, type.getCode(), objectId, 0, null);
    }

    protected void assertCode(JsonNode root, int expected) {
        assertEquals(expected, root.get("code").asInt(), "响应: " + root);
    }
}
