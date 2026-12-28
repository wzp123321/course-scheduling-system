package com.css.common.log;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.entity.Attachment;
import com.css.common.log.entity.OperationLog;
import com.css.common.security.SourceClientContext;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.FieldErrorVO;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * OperationLogger 统一写入入口测试（tasks 4.1）：
 * - 写入一条记录并绑定多张附件（1–3 张，重复 ID 去重）；
 * - 超过 3 张 → 40001 且不落库；
 * - 附件不存在/他人/已绑定 → 40401，外层事务回滚后 operation_log 不残留、附件绑定被撤销；
 * - 强制 MANDATORY 传播（无事务调用抛 IllegalTransactionStateException）；
 * - sourceClient 为空取 SourceClientContext.current()；remark 截断 500。
 */
class OperationLoggerTest extends AbstractApiTest {

    @Autowired
    private OperationLogger operationLogger;

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Autowired
    private AttachmentMapper attachmentMapper;

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private StudentMapper studentMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @AfterEach
    void clearSourceClientContext() {
        SourceClientContext.clear();
    }

    // ------------------------------------------------------------------ 成功写入

    @Test
    @Transactional
    void writePersistsLogAndBindsDeduplicatedAttachments() {
        Teacher teacher = createTeacher("13910000001");
        Student student = createStudent(teacher.getId(), "张三");
        Long a1 = createAttachment(teacher.getId(), "/uploads/2026/12/a1.png", null);
        Long a2 = createAttachment(teacher.getId(), "/uploads/2026/12/a2.png", null);
        Long a3 = createAttachment(teacher.getId(), "/uploads/2026/12/a3.png", null);

        // 重复 ID a1 应去重，最终绑定 3 张
        Long logId = operationLogger.write(new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.LESSON, 9001L, OperationAction.LESSON_COMPLETE,
                "PENDING", "COMPLETED",
                "完成课次", "{\"actualMinutes\":90}",
                Arrays.asList(a1, a1, a2, a3), SourceClient.WEB_WORKBENCH));

        assertNotNull(logId);
        OperationLog log = operationLogMapper.selectById(logId);
        assertNotNull(log);
        assertEquals(teacher.getId(), log.getTeacherId());
        assertEquals(student.getId(), log.getStudentId());
        assertEquals("LESSON", log.getObjectType());
        assertEquals(9001L, log.getObjectId());
        assertEquals("LESSON_COMPLETE", log.getAction());
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("COMPLETED", log.getToStatus());
        assertEquals("完成课次", log.getRemark());
        assertEquals("{\"actualMinutes\":90}", log.getExtra());
        assertEquals(teacher.getId(), log.getActorId());
        assertEquals("web-workbench", log.getSourceClient());
        assertNotNull(log.getCreatedAt());

        List<Attachment> bound = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getLogId, logId)
                .orderByAsc(Attachment::getId));
        assertEquals(3, bound.size());
        assertEquals(List.of(a1, a2, a3), bound.stream().map(Attachment::getId).toList());
    }

    @Test
    @Transactional
    void writeSupportsCreateActionWithNullFromStatusAndSingleAttachment() {
        Teacher teacher = createTeacher("13910000002");
        Student student = createStudent(teacher.getId(), "李四");
        Long a1 = createAttachment(teacher.getId(), "/uploads/2026/12/single.png", null);

        Long logId = operationLogger.write(new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.LESSON, 9002L, OperationAction.LESSON_CREATE,
                null, "PENDING",
                null, null,
                List.of(a1), SourceClient.WEB_ADMIN));

        OperationLog log = operationLogMapper.selectById(logId);
        assertNotNull(log);
        assertNull(log.getFromStatus());
        assertEquals("PENDING", log.getToStatus());
        assertEquals("", log.getRemark());
        assertNull(log.getExtra());
        // 单张附件绑定成功
        assertEquals(logId, attachmentMapper.selectById(a1).getLogId());
    }

    @Test
    @Transactional
    void writeFallsBackToSourceClientContextAndTruncatesRemark() {
        Teacher teacher = createTeacher("13910000003");
        Student student = createStudent(teacher.getId(), "王五");
        SourceClientContext.set(SourceClient.MINIAPP);
        String longRemark = "备".repeat(520);

        // sourceClient 传 null → 取 SourceClientContext.current() = miniapp
        Long logId = operationLogger.write(new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.STUDENT, student.getId(), OperationAction.STUDENT_PAUSE,
                "ACTIVE", "PAUSED",
                longRemark, null,
                List.of(), null));

        OperationLog log = operationLogMapper.selectById(logId);
        assertNotNull(log);
        assertEquals("miniapp", log.getSourceClient());
        assertEquals(500, log.getRemark().length());
        assertEquals("备".repeat(500), log.getRemark());
        assertEquals("STUDENT", log.getObjectType());
        assertEquals("STUDENT_PAUSE", log.getAction());
    }

    @Test
    @Transactional
    void writeWithoutSourceClientAndContextRecordsSystem() {
        Teacher teacher = createTeacher("13910000004");
        Student student = createStudent(teacher.getId(), "赵六");
        SourceClientContext.clear();

        Long logId = operationLogger.write(new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.BILL, 7001L, OperationAction.BILL_GENERATE,
                null, "UNPAID",
                "生成收费单", null,
                null, null));

        OperationLog log = operationLogMapper.selectById(logId);
        assertNotNull(log);
        assertEquals("system", log.getSourceClient());
        assertEquals("BILL_GENERATE", log.getAction());
    }

    // ------------------------------------------------------------------ 事务约束与回滚

    @Test
    void writeRequiresActiveTransaction() {
        Teacher teacher = createTeacher("13910000005");
        Student student = createStudent(teacher.getId(), "钱七");
        OperationWriteCommand cmd = new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.STUDENT, student.getId(), OperationAction.STUDENT_CLOSE,
                "ACTIVE", "CLOSED",
                "", null, null, SourceClient.WEB_ADMIN);

        assertThrows(IllegalTransactionStateException.class, () -> operationLogger.write(cmd));
        assertEquals(0L, countLogs(teacher.getId(), student.getId()));
    }

    @Test
    void writeWithMissingStudentIdThrows40001FieldErrorsAndWritesNoLog() {
        Teacher teacher = createTeacher("13910000009");
        OperationWriteCommand cmd = new OperationWriteCommand(
                teacher.getId(), null,
                OperationObjectType.STUDENT, 8001L, OperationAction.STUDENT_CLOSE,
                "ACTIVE", "CLOSED",
                "缺少学生", null, List.of(), SourceClient.WEB_ADMIN);

        BizException ex = assertThrows(BizException.class,
                () -> transactionTemplate.executeWithoutResult(status -> operationLogger.write(cmd)));

        assertEquals(ErrorCode.PARAM_INVALID, ex.getErrorCode());
        assertEquals(40001, ex.getErrorCode().getCode());
        assertEquals(Map.of("fieldErrors", List.of(new FieldErrorVO("studentId", "studentId 不能为空"))),
                ex.getData());
        assertEquals(0L, operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getTeacherId, teacher.getId())));
    }

    @Test
    void writeWithMoreThanThreeAttachmentsThrows40001AndLeavesNoLog() {
        Teacher teacher = createTeacher("13910000006");
        Student student = createStudent(teacher.getId(), "孙八");
        Long a1 = createAttachment(teacher.getId(), "/uploads/2026/12/1.png", null);
        Long a2 = createAttachment(teacher.getId(), "/uploads/2026/12/2.png", null);
        Long a3 = createAttachment(teacher.getId(), "/uploads/2026/12/3.png", null);
        Long a4 = createAttachment(teacher.getId(), "/uploads/2026/12/4.png", null);
        OperationWriteCommand cmd = new OperationWriteCommand(
                teacher.getId(), student.getId(),
                OperationObjectType.LESSON, 9003L, OperationAction.LESSON_LEAVE,
                "PENDING", "LEAVE",
                "4 张图片", null, List.of(a1, a2, a3, a4), SourceClient.WEB_ADMIN);

        BizException ex = assertThrows(BizException.class,
                () -> transactionTemplate.executeWithoutResult(status -> operationLogger.write(cmd)));

        assertEquals(ErrorCode.PARAM_INVALID, ex.getErrorCode());
        assertEquals(40001, ex.getErrorCode().getCode());
        assertEquals("参数校验失败", ex.getMessage());
        assertEquals(Map.of("fieldErrors", List.of(new FieldErrorVO("attachmentIds", "最多上传 3 张图片"))),
                ex.getData(), "附件超限应返回字段级 fieldErrors");
        // 操作记录不残留，附件均未被绑定
        assertEquals(0L, countLogs(teacher.getId(), student.getId()));
        for (Long id : List.of(a1, a2, a3, a4)) {
            assertNull(attachmentMapper.selectById(id).getLogId());
        }
    }

    @Test
    void writeWithUnbindableAttachmentThrows40401AndRollsBackTransaction() {
        Teacher teacherA = createTeacher("13910000007");
        Teacher teacherB = createTeacher("13910000008");
        Student studentA = createStudent(teacherA.getId(), "周九");
        // 他人的未绑定附件
        Long otherTeacherAttachment = createAttachment(teacherB.getId(), "/uploads/2026/12/other.png", null);
        // 本人的已绑定附件（log_id 非空）
        Long alreadyBoundAttachment = createAttachment(teacherA.getId(), "/uploads/2026/12/bound.png", 888888L);
        // 本人的合法未绑定附件：与非法附件同批提交时必须随回滚恢复 log_id=NULL
        Long validAttachment = createAttachment(teacherA.getId(), "/uploads/2026/12/valid.png", null);

        List<List<Long>> badCases = List.of(
                List.of(999999999L),
                List.of(otherTeacherAttachment),
                List.of(alreadyBoundAttachment),
                // 先绑定 validAttachment 再遇到他人附件，验证事务回滚后绑定被撤销
                List.of(validAttachment, otherTeacherAttachment)
        );

        for (List<Long> attachmentIds : badCases) {
            OperationWriteCommand cmd = new OperationWriteCommand(
                    teacherA.getId(), studentA.getId(),
                    OperationObjectType.BILL, 7002L, OperationAction.BILL_MARK_PAID,
                    "UNPAID", "PAID",
                    "收款", null, attachmentIds, SourceClient.WEB_ADMIN);

            BizException ex = assertThrows(BizException.class,
                    () -> transactionTemplate.executeWithoutResult(status -> operationLogger.write(cmd)));

            assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
            assertEquals(40401, ex.getErrorCode().getCode());
            // 外层事务回滚后 operation_log 不残留
            assertEquals(0L, countLogs(teacherA.getId(), studentA.getId()));
        }

        // 附件状态保持原样
        assertNull(attachmentMapper.selectById(otherTeacherAttachment).getLogId());
        assertEquals(888888L, attachmentMapper.selectById(alreadyBoundAttachment).getLogId());
        assertNull(attachmentMapper.selectById(validAttachment).getLogId());
    }

    // ------------------------------------------------------------------ helpers

    private long countLogs(Long teacherId, Long studentId) {
        long count = operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getTeacherId, teacherId)
                .eq(OperationLog::getStudentId, studentId));
        return count;
    }

    private Teacher createTeacher(String phone) {
        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash("$2a$10$testpasswordhashtestpasswordhashtestpasswordhashtestpasswo");
        teacher.setName("教师" + phone.substring(phone.length() - 4));
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        assertNotNull(teacher.getId());
        return teacher;
    }

    private Student createStudent(Long teacherId, String name) {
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
        return student;
    }

    private Long createAttachment(Long teacherId, String url, Long logId) {
        Attachment attachment = new Attachment();
        attachment.setTeacherId(teacherId);
        attachment.setLogId(logId);
        attachment.setUrl(url);
        attachment.setOriginalName("img.png");
        attachment.setContentType("image/png");
        attachment.setSizeBytes(100L);
        attachment.setCreatedAt(DateTimeUtil.now().withNano(0));
        attachmentMapper.insert(attachment);
        assertNotNull(attachment.getId());
        return attachment.getId();
    }
}
