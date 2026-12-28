package com.css.lesson;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.common.enums.SourceClient;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.mapper.LessonNoteMapper;
import com.css.lesson.service.LessonQuery;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 课次测试公共基座：直接经 Mapper 造数（不依赖 W3/W4 的 student/billing 服务），
 * 提供 MockMvc 请求与 JSON 解析辅助；每个测试方法在事务内执行并回滚。
 */
@Transactional
abstract class LessonTestSupport extends AbstractApiTest {

    protected static final String SOURCE_WORKBENCH = "web-workbench";
    protected static final String SOURCE_ADMIN = "web-admin";

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired
    protected TeacherMapper teacherMapper;
    @Autowired
    protected SubjectMapper subjectMapper;
    @Autowired
    protected StudentMapper studentMapper;
    @Autowired
    protected CourseMapper courseMapper;
    @Autowired
    protected StudentPriceMapper studentPriceMapper;
    @Autowired
    protected SlotMapper slotMapper;
    @Autowired
    protected LessonMapper lessonMapper;
    @Autowired
    protected LessonNoteMapper lessonNoteMapper;
    @Autowired
    protected BillMapper billMapper;
    @Autowired
    protected BillItemMapper billItemMapper;
    @Autowired
    protected OperationLogMapper operationLogMapper;
    @Autowired
    protected AttachmentMapper attachmentMapper;

    // ------------------------------------------------------------------ 造数

    protected Teacher createTeacher(String name) {
        Teacher teacher = new Teacher();
        teacher.setPhone("139" + String.format("%08d", PHONE_SEQ.incrementAndGet()));
        teacher.setPasswordHash("not-used-in-lesson-tests");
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
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(true);
        subject.setSortOrder(sortOrder);
        subjectMapper.insert(subject);
        return subject;
    }

    protected Student createStudent(String name) {
        Student student = new Student();
        student.setName(name);
        student.setGradeCode("SENIOR_1");
        student.setStatus("ACTIVE");
        studentMapper.insert(student);
        return student;
    }

    protected Course createCourse(long teacherId, long studentId, long subjectId) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus("ACTIVE");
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

    /** 默认 120 分钟时段（19:00–21:00）。 */
    protected Slot createSlot(long teacherId, String name) {
        return createSlot(teacherId, name, LocalTime.of(19, 0), LocalTime.of(21, 0), 1);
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

    protected BillItem createBillItem(long billId, long subjectId, String itemType, String sourceMonth, int unitPrice) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(subjectId);
        item.setItemType(itemType);
        item.setSourceMonth(sourceMonth);
        item.setLessonCount(1);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(unitPrice);
        billItemMapper.insert(item);
        return item;
    }

    protected Attachment createAttachment(long teacherId, String url) {
        Attachment attachment = new Attachment();
        attachment.setTeacherId(teacherId);
        attachment.setLogId(null);
        attachment.setUrl(url);
        attachment.setOriginalName("a.png");
        attachment.setContentType("image/png");
        attachment.setSizeBytes(10L);
        attachmentMapper.insert(attachment);
        return attachment;
    }

    protected Lesson newLesson(long teacherId, long studentId, long courseId, LocalDate date, Slot slot, String status) {
        return newLesson(teacherId, studentId, courseId, date, slot, status, null);
    }

    /**
     * 直接插入课次（默认 120 分钟、NEW 来源、未暂停、无折价）。
     *
     * @param belongMonthOverride 指定 belongMonth（顺延待排 lessonDate=null 时必须指定）
     */
    protected Lesson newLesson(long teacherId, long studentId, long courseId, LocalDate date, Slot slot,
                               String status, String belongMonthOverride) {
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
        lesson.setBillId(null);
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

    /** 直接插入一条课后记录（绕过状态校验，用于造已有记录的纠错/补录场景）。 */
    protected LessonNote createNoteRow(long lessonId, String content, String homework, String feedback) {
        LessonNote note = new LessonNote();
        note.setLessonId(lessonId);
        note.setContent(content);
        note.setHomework(homework);
        note.setFeedback(feedback);
        lessonNoteMapper.insert(note);
        return note;
    }

    /** 直接插入某原课次的顺延待排子记录（origin_type=DEFER、origin_lesson_id=原课次，指定状态）。 */
    protected Lesson insertDeferredChild(Lesson origin, String status) {
        Lesson child = new Lesson();
        child.setTeacherId(origin.getTeacherId());
        child.setStudentId(origin.getStudentId());
        child.setCourseId(origin.getCourseId());
        child.setLessonDate(null);
        child.setSlotId(origin.getSlotId());
        child.setSlotName(origin.getSlotName());
        child.setSlotStart(origin.getSlotStart());
        child.setSlotEnd(origin.getSlotEnd());
        child.setPlannedMinutes(origin.getPlannedMinutes());
        child.setActualMinutes(null);
        child.setShortMinutes(0);
        child.setStatus(status);
        child.setBillId(origin.getBillId());
        child.setOriginType("DEFER");
        child.setOriginLessonId(origin.getId());
        child.setPausedPending(false);
        child.setDeductionState(null);
        child.setDeductionAmount(0);
        child.setBelongMonth(origin.getBelongMonth());
        child.setRemark("");
        lessonMapper.insert(child);
        return child;
    }

    // ------------------------------------------------------------------ 请求与断言辅助
    protected String bearer(long teacherId) {
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1390000" + teacherId);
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

    protected MvcResult putReq(long teacherId, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", SOURCE_ADMIN);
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
        assertEquals(expected, codeOf(result), "响应 code 不符: " + result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected void assertOk(MvcResult result) throws Exception {
        assertCode(0, result);
    }

    protected List<Long> idsOf(JsonNode arrayNode) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ids.add(node.path("id").asLong());
        }
        return ids;
    }

    protected List<String> textsOf(JsonNode arrayNode, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            values.add(node.path(field).asText());
        }
        return values;
    }

    // ------------------------------------------------------------------ 数据库校验辅助

    protected Lesson reload(long lessonId) {
        return lessonMapper.selectById(lessonId);
    }

    /** 某课次的全部操作记录（按 id 升序，即写入顺序）。 */
    protected List<OperationLog> logsOf(long lessonId) {
        return operationLogMapper.selectList(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getObjectType, "LESSON")
                .eq(OperationLog::getObjectId, lessonId)
                .orderByAsc(OperationLog::getId));
    }

    protected List<OperationLog> logsOfAction(long lessonId, String action) {
        List<OperationLog> matched = new ArrayList<>();
        for (OperationLog log : logsOf(lessonId)) {
            if (action.equals(log.getAction())) {
                matched.add(log);
            }
        }
        return matched;
    }

    protected OperationLog singleLog(long lessonId, String action) {
        List<OperationLog> matched = logsOfAction(lessonId, action);
        assertEquals(1, matched.size(), "期望课次 " + lessonId + " 恰有 1 条 " + action + " 操作记录，实际 " + matched.size());
        return matched.get(0);
    }

    protected long countLiveLessons(long studentId) {
        return lessonMapper.selectCount(LessonQuery.live(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getStudentId, studentId)));
    }

    protected SourceClient workbench() {
        return SourceClient.WEB_WORKBENCH;
    }
}
