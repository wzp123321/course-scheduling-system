package com.css;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.mapper.AgentToolCallMapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.mapper.RefundItemMapper;
import com.css.billing.mapper.RefundMapper;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.OperationLogMapper;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.mapper.LessonNoteMapper;
import com.css.slot.mapper.SlotMapper;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实体 / Mapper 基座冒烟测试：验证 MyBatis-Plus 映射（字段类型、下划线转驼峰、自增主键、布尔/时间/月份列、分页插件）。
 */
class MapperSmokeTest extends AbstractApiTest {

    @Autowired
    private SubjectMapper subjectMapper;

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private LessonMapper lessonMapper;

    @Autowired
    private BillMapper billMapper;

    @Autowired
    private StudentMapper studentMapper;

    @Autowired
    private StudentPriceMapper studentPriceMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private SlotMapper slotMapper;

    @Autowired
    private LessonNoteMapper lessonNoteMapper;

    @Autowired
    private BillItemMapper billItemMapper;

    @Autowired
    private BillDeductionMapper billDeductionMapper;

    @Autowired
    private RefundMapper refundMapper;

    @Autowired
    private RefundItemMapper refundItemMapper;

    @Autowired
    private RefundPendingMapper refundPendingMapper;

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Autowired
    private AttachmentMapper attachmentMapper;

    @Autowired
    private AgentConversationMapper agentConversationMapper;

    @Autowired
    private AgentMessageMapper agentMessageMapper;

    @Autowired
    private AgentRunMapper agentRunMapper;

    @Autowired
    private AgentRunEventMapper agentRunEventMapper;

    @Autowired
    private AgentToolCallMapper agentToolCallMapper;

    @Autowired
    private AgentActionMapper agentActionMapper;

    @Test
    void allTwentyTwoMappersAreRegisteredAsBeans() {
        assertNotNull(subjectMapper);
        assertNotNull(teacherMapper);
        assertNotNull(studentMapper);
        assertNotNull(studentPriceMapper);
        assertNotNull(courseMapper);
        assertNotNull(slotMapper);
        assertNotNull(lessonMapper);
        assertNotNull(lessonNoteMapper);
        assertNotNull(billMapper);
        assertNotNull(billItemMapper);
        assertNotNull(billDeductionMapper);
        assertNotNull(refundMapper);
        assertNotNull(refundItemMapper);
        assertNotNull(refundPendingMapper);
        assertNotNull(operationLogMapper);
        assertNotNull(attachmentMapper);
        assertNotNull(agentConversationMapper);
        assertNotNull(agentMessageMapper);
        assertNotNull(agentRunMapper);
        assertNotNull(agentRunEventMapper);
        assertNotNull(agentToolCallMapper);
        assertNotNull(agentActionMapper);
        // 22 个 Mapper 均可执行基础查询（空表计数；助手六张表在独立测试库迁移后为空）
        assertEquals(0L, operationLogMapper.selectCount(null));
        assertEquals(0L, attachmentMapper.selectCount(null));
        assertEquals(0L, studentMapper.selectCount(null));
        assertEquals(0L, courseMapper.selectCount(null));
        assertEquals(0L, studentPriceMapper.selectCount(null));
        assertEquals(0L, slotMapper.selectCount(null));
        assertEquals(0L, lessonNoteMapper.selectCount(null));
        assertEquals(0L, billItemMapper.selectCount(null));
        assertEquals(0L, billDeductionMapper.selectCount(null));
        assertEquals(0L, refundMapper.selectCount(null));
        assertEquals(0L, refundItemMapper.selectCount(null));
        assertEquals(0L, refundPendingMapper.selectCount(null));
        assertEquals(0L, agentConversationMapper.selectCount(null));
        assertEquals(0L, agentMessageMapper.selectCount(null));
        assertEquals(0L, agentRunMapper.selectCount(null));
        assertEquals(0L, agentRunEventMapper.selectCount(null));
        assertEquals(0L, agentToolCallMapper.selectCount(null));
        assertEquals(0L, agentActionMapper.selectCount(null));
    }

    @Test
    void subjectMapperReadsSeedRow() {
        List<Subject> subjects = subjectMapper.selectList(null);
        assertEquals(1, subjects.size());
        Subject subject = subjects.get(0);
        assertEquals("语文", subject.getName());
        assertEquals(Boolean.TRUE, subject.getEnabled());
        assertEquals(1, subject.getSortOrder());
        assertNotNull(subject.getCreatedAt());
        assertNotNull(subject.getUpdatedAt());
    }

    @Test
    @Transactional
    void entitiesRoundTripThroughMybatisPlus() {
        // teacher：布尔列 + 数据库默认时间戳 + 自增主键
        Teacher teacher = new Teacher();
        teacher.setPhone("13900000001");
        teacher.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUV");
        teacher.setName("王老师");
        teacher.setCity("杭州");
        teacher.setProfileCompleted(false);
        teacherMapper.insert(teacher);
        assertNotNull(teacher.getId());
        Teacher loadedTeacher = teacherMapper.selectById(teacher.getId());
        assertEquals("13900000001", loadedTeacher.getPhone());
        assertEquals("王老师", loadedTeacher.getName());
        assertEquals(Boolean.FALSE, loadedTeacher.getProfileCompleted());
        assertNull(loadedTeacher.getLastLoginAt());
        assertNotNull(loadedTeacher.getCreatedAt());
        assertNotNull(loadedTeacher.getUpdatedAt());

        // lesson：DATE / TIME / TINYINT(1) / NULL 列
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacher.getId());
        lesson.setStudentId(100L);
        lesson.setCourseId(200L);
        lesson.setLessonDate(LocalDate.of(2026, 12, 21));
        lesson.setSlotId(300L);
        lesson.setSlotName("晚一");
        lesson.setSlotStart(LocalTime.of(19, 0));
        lesson.setSlotEnd(LocalTime.of(20, 30));
        lesson.setPlannedMinutes(90);
        lesson.setShortMinutes(0);
        lesson.setDeductionAmount(0);
        lesson.setStatus("PENDING");
        lesson.setOriginType("NEW");
        lesson.setPausedPending(false);
        lesson.setBelongMonth("2026-12");
        lesson.setRemark("");
        lessonMapper.insert(lesson);

        Lesson loadedLesson = lessonMapper.selectById(lesson.getId());
        assertEquals(LocalDate.of(2026, 12, 21), loadedLesson.getLessonDate());
        assertEquals(LocalTime.of(19, 0), loadedLesson.getSlotStart());
        assertEquals(LocalTime.of(20, 30), loadedLesson.getSlotEnd());
        assertEquals(90, loadedLesson.getPlannedMinutes());
        assertEquals("PENDING", loadedLesson.getStatus());
        assertEquals("NEW", loadedLesson.getOriginType());
        assertEquals(Boolean.FALSE, loadedLesson.getPausedPending());
        assertEquals("2026-12", loadedLesson.getBelongMonth());
        assertNull(loadedLesson.getActualMinutes());
        assertNull(loadedLesson.getDeductionState());
        assertNull(loadedLesson.getBillId());
        assertNotNull(loadedLesson.getCreatedAt());

        // 顺延待排：lesson_date 为 NULL
        Lesson deferred = new Lesson();
        deferred.setTeacherId(teacher.getId());
        deferred.setStudentId(100L);
        deferred.setCourseId(200L);
        deferred.setLessonDate(null);
        deferred.setSlotName("晚一");
        deferred.setSlotStart(LocalTime.of(19, 0));
        deferred.setSlotEnd(LocalTime.of(20, 30));
        deferred.setPlannedMinutes(90);
        deferred.setShortMinutes(0);
        deferred.setDeductionAmount(0);
        deferred.setStatus("DEFERRED_PENDING");
        deferred.setOriginType("DEFER");
        deferred.setOriginLessonId(lesson.getId());
        deferred.setPausedPending(false);
        deferred.setBelongMonth("2026-12");
        deferred.setRemark("");
        lessonMapper.insert(deferred);
        Lesson loadedDeferred = lessonMapper.selectById(deferred.getId());
        assertNull(loadedDeferred.getLessonDate());
        assertEquals("DEFERRED_PENDING", loadedDeferred.getStatus());
        assertEquals(lesson.getId(), loadedDeferred.getOriginLessonId());

        // bill：month 列 + DATE 付款日期 + 金额（分）
        Bill bill = new Bill();
        bill.setTeacherId(teacher.getId());
        bill.setStudentId(100L);
        bill.setMonth("2026-12");
        bill.setTotalAmount(20000);
        bill.setStatus("UNPAID");
        bill.setRemark("");
        billMapper.insert(bill);
        Bill loadedBill = billMapper.selectById(bill.getId());
        assertEquals("2026-12", loadedBill.getMonth());
        assertEquals(20000, loadedBill.getTotalAmount());
        assertEquals("UNPAID", loadedBill.getStatus());
        assertNull(loadedBill.getPaidDate());
        assertNotNull(loadedBill.getCreatedAt());
        assertNotNull(loadedBill.getUpdatedAt());

        // 分页插件（PaginationInnerInterceptor）可用
        Page<Subject> page = subjectMapper.selectPage(new Page<>(1, 10), null);
        assertEquals(1, page.getTotal());
        assertEquals(1, page.getRecords().size());
        assertTrue(page.getRecords().stream().anyMatch(s -> "语文".equals(s.getName())));
        assertFalse(page.getRecords().isEmpty());
    }
}
