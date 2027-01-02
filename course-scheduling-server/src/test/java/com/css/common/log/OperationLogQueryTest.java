package com.css.common.log;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.entity.Attachment;
import com.css.common.log.entity.OperationLog;
import com.css.common.log.vo.AttachmentVO;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 操作记录查询测试（tasks 4.2）：
 * - OperationLogService.pageByStudent：只返回本人该学生记录、倒序（create_time DESC, id DESC）、分页形状、
 *   objectType 过滤、中文标签（对象类型/动作/from-to 状态/来源端）、extra 解析（失败置 null）、附件 url；
 * - OperationLogService.listByObject：按对象倒序、teacher 隔离；
 * - OperationLogController：GET /api/students/{id}/operation-logs（200、40401、401、objectType 非法 40001）。
 */
class OperationLogQueryTest extends AbstractApiTest {

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 12, 1, 10, 0, 0);

    @Autowired
    private OperationLogService operationLogService;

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

    // ------------------------------------------------------------------ pageByStudent（Service）

    @Test
    void pageByStudentReturnsOwnLogsDescWithLabelsAndAttachments() {
        Teacher teacherA = createTeacher("13920000001", "王老师");
        Teacher teacherB = createTeacher("13920000002", "李老师");
        Student studentA = createStudent(teacherA.getId(), "学生甲");
        Student studentA2 = createStudent(teacherA.getId(), "学生甲二");
        Student studentB = createStudent(teacherB.getId(), "学生乙");

        Long l1 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.LESSON, 101L,
                OperationAction.LESSON_CREATE, null, "PENDING", "新增排课", null, SourceClient.WEB_ADMIN, BASE);
        Long l2 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.BILL, 201L,
                OperationAction.BILL_MARK_PAID, "UNPAID", "PAID", "收款", "{\"originalPaidDate\":\"2026-12-28\"}",
                SourceClient.WEB_ADMIN, BASE.plusMinutes(1));
        Long l3 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.REFUND, 301L,
                OperationAction.REFUND_MARK_REFUNDED, "PENDING_REFUND", "REFUNDED", "", "{not-valid-json",
                SourceClient.MINIAPP, BASE.plusMinutes(2));
        Long l4 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.REFUND_PENDING, 401L,
                OperationAction.REFUND_PENDING_PROCESS, "PENDING", "PROCESSED", "已转账", null,
                SourceClient.SYSTEM, BASE.plusMinutes(3));
        Long l5 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.STUDENT, studentA.getId(),
                OperationAction.STUDENT_PAUSE, "ACTIVE", "PAUSED", "家长要求暂停", null,
                SourceClient.WEB_WORKBENCH, BASE.plusMinutes(4));

        Long att1 = insertAttachment(teacherA.getId(), l2, "/uploads/2026/12/pay1.png");
        Long att2 = insertAttachment(teacherA.getId(), l2, "/uploads/2026/12/pay2.png");

        // 干扰数据：其他教师的记录（即使 student_id 相同）、本人其他学生的记录
        insertLog(teacherB.getId(), studentA.getId(), OperationObjectType.LESSON, 102L,
                OperationAction.LESSON_COMPLETE, "PENDING", "COMPLETED", "他人记录", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(5));
        insertLog(teacherA.getId(), studentA2.getId(), OperationObjectType.LESSON, 103L,
                OperationAction.LESSON_COMPLETE, "PENDING", "COMPLETED", "另一学生", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(6));
        insertLog(teacherB.getId(), studentB.getId(), OperationObjectType.STUDENT, studentB.getId(),
                OperationAction.STUDENT_CLOSE, "ACTIVE", "CLOSED", "", null, SourceClient.WEB_ADMIN, BASE);

        PageResult<OperationLogVO> result =
                operationLogService.pageByStudent(studentA.getId(), teacherA.getId(), null, 1, 20);

        assertEquals(5L, result.total());
        assertEquals(1, result.page());
        assertEquals(20, result.size());
        List<OperationLogVO> list = result.list();
        assertEquals(5, list.size());
        // 倒序：create_time DESC, id DESC
        assertEquals(List.of(l5, l4, l3, l2, l1), list.stream().map(OperationLogVO::id).toList());

        // L5：STUDENT 暂停（web-workbench）
        OperationLogVO v5 = list.get(0);
        assertEquals("STUDENT", v5.objectType());
        assertEquals("学生", v5.objectTypeLabel());
        assertEquals(studentA.getId(), v5.objectId());
        assertEquals("STUDENT_PAUSE", v5.action());
        assertEquals("暂停", v5.actionLabel());
        assertEquals("ACTIVE", v5.fromStatus());
        assertEquals("在读", v5.fromStatusLabel());
        assertEquals("PAUSED", v5.toStatus());
        assertEquals("暂停", v5.toStatusLabel());
        assertEquals("家长要求暂停", v5.remark());
        assertNull(v5.extra());
        assertTrue(v5.attachments().isEmpty());
        assertEquals(teacherA.getId(), v5.actorId());
        assertEquals("王老师", v5.actorName());
        assertEquals("web-workbench", v5.sourceClient());
        assertEquals("Web 工作台", v5.sourceClientLabel());
        assertEquals(BASE.plusMinutes(4), v5.createdAt());

        // L4：REFUND_PENDING 标记已转账（system）
        OperationLogVO v4 = list.get(1);
        assertEquals("未挂账退款", v4.objectTypeLabel());
        assertEquals("标记已转账", v4.actionLabel());
        assertEquals("PENDING", v4.fromStatus());
        assertEquals("待处理", v4.fromStatusLabel());
        assertEquals("PROCESSED", v4.toStatus());
        assertEquals("已处理", v4.toStatusLabel());
        assertEquals("system", v4.sourceClient());
        assertEquals("系统任务", v4.sourceClientLabel());

        // L3：REFUND 标记已退（miniapp）；extra 非法 JSON → null
        OperationLogVO v3 = list.get(2);
        assertEquals("退费单", v3.objectTypeLabel());
        assertEquals("标记已退", v3.actionLabel());
        assertEquals("待退", v3.fromStatusLabel());
        assertEquals("已退", v3.toStatusLabel());
        assertEquals("miniapp", v3.sourceClient());
        assertEquals("小程序", v3.sourceClientLabel());
        assertEquals("", v3.remark());
        assertNull(v3.extra());

        // L2：BILL 标记已收（web-admin）；extra 解析为 Map；2 张附件按 id 升序
        OperationLogVO v2 = list.get(3);
        assertEquals("收费单", v2.objectTypeLabel());
        assertEquals("标记已收", v2.actionLabel());
        assertEquals("未收", v2.fromStatusLabel());
        assertEquals("已收", v2.toStatusLabel());
        assertNotNull(v2.extra());
        assertEquals("2026-12-28", v2.extra().get("originalPaidDate"));
        assertEquals("Web 管理后台", v2.sourceClientLabel());
        assertEquals(2, v2.attachments().size());
        assertEquals(att1, v2.attachments().get(0).id());
        assertTrue(v2.attachments().get(0).url().matches("^/uploads/2026/12/pay1\\.png\\?exp=\\d+&sig=[0-9a-f]{64}$"),
                "附件应返回带短时签名的 URL: " + v2.attachments().get(0).url());
        assertEquals(att2, v2.attachments().get(1).id());
        assertTrue(v2.attachments().get(1).url().matches("^/uploads/2026/12/pay2\\.png\\?exp=\\d+&sig=[0-9a-f]{64}$"),
                "附件应返回带短时签名的 URL: " + v2.attachments().get(1).url());

        // L1：LESSON 新增排课，fromStatus=null → fromStatusLabel=null
        OperationLogVO v1 = list.get(4);
        assertEquals("课次", v1.objectTypeLabel());
        assertEquals("新增排课", v1.actionLabel());
        assertNull(v1.fromStatus());
        assertNull(v1.fromStatusLabel());
        assertEquals("PENDING", v1.toStatus());
        assertEquals("待上课", v1.toStatusLabel());
        assertTrue(v1.attachments().isEmpty());
        assertNull(v1.extra());
        assertEquals(101L, v1.objectId());
    }

    @Test
    void pageByStudentFiltersByObjectTypeAndPaginates() {
        Teacher teacher = createTeacher("13920000003", "陈老师");
        Student student = createStudent(teacher.getId(), "学生丙");

        Long lesson1 = insertLog(teacher.getId(), student.getId(), OperationObjectType.LESSON, 1L,
                OperationAction.LESSON_CREATE, null, "PENDING", "", null, SourceClient.WEB_ADMIN, BASE);
        Long lesson2 = insertLog(teacher.getId(), student.getId(), OperationObjectType.LESSON, 2L,
                OperationAction.LESSON_CREATE, null, "PENDING", "", null, SourceClient.WEB_ADMIN, BASE.plusMinutes(1));
        Long lesson3 = insertLog(teacher.getId(), student.getId(), OperationObjectType.LESSON, 3L,
                OperationAction.LESSON_CREATE, null, "PENDING", "", null, SourceClient.WEB_ADMIN, BASE.plusMinutes(2));
        Long bill1 = insertLog(teacher.getId(), student.getId(), OperationObjectType.BILL, 1L,
                OperationAction.BILL_GENERATE, null, "UNPAID", "", null, SourceClient.WEB_ADMIN, BASE.plusMinutes(3));
        Long bill2 = insertLog(teacher.getId(), student.getId(), OperationObjectType.BILL, 2L,
                OperationAction.BILL_MARK_PAID, "UNPAID", "PAID", "", null, SourceClient.WEB_ADMIN, BASE.plusMinutes(4));

        // 第 1 页 size=2：最新两条 BILL
        PageResult<OperationLogVO> p1 =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 1, 2);
        assertEquals(5L, p1.total());
        assertEquals(1, p1.page());
        assertEquals(2, p1.size());
        assertEquals(List.of(bill2, bill1), p1.list().stream().map(OperationLogVO::id).toList());

        // 第 2 页
        PageResult<OperationLogVO> p2 =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 2, 2);
        assertEquals(5L, p2.total());
        assertEquals(2, p2.page());
        assertEquals(List.of(lesson3, lesson2), p2.list().stream().map(OperationLogVO::id).toList());

        // 第 3 页仅剩 1 条
        PageResult<OperationLogVO> p3 =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 3, 2);
        assertEquals(5L, p3.total());
        assertEquals(1, p3.list().size());
        assertEquals(lesson1, p3.list().get(0).id());

        // 超出末页：list 为空，total 不变
        PageResult<OperationLogVO> p4 =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 4, 2);
        assertEquals(5L, p4.total());
        assertTrue(p4.list().isEmpty());

        // objectType 过滤：LESSON 3 条（倒序）
        PageResult<OperationLogVO> onlyLesson =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), OperationObjectType.LESSON, 1, 10);
        assertEquals(3L, onlyLesson.total());
        assertEquals(List.of(lesson3, lesson2, lesson1), onlyLesson.list().stream().map(OperationLogVO::id).toList());
        assertTrue(onlyLesson.list().stream().allMatch(vo -> "LESSON".equals(vo.objectType())));

        // objectType 过滤：BILL 2 条
        PageResult<OperationLogVO> onlyBill =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), OperationObjectType.BILL, 1, 10);
        assertEquals(2L, onlyBill.total());
        assertEquals(List.of(bill2, bill1), onlyBill.list().stream().map(OperationLogVO::id).toList());

        // objectType 过滤：无数据 → 空页
        PageResult<OperationLogVO> onlyRefund =
                operationLogService.pageByStudent(student.getId(), teacher.getId(), OperationObjectType.REFUND, 1, 10);
        assertEquals(0L, onlyRefund.total());
        assertTrue(onlyRefund.list().isEmpty());
        assertEquals(1, onlyRefund.page());
        assertEquals(10, onlyRefund.size());

        // 非法分页参数 → 40001
        BizException pageEx = assertThrows(BizException.class,
                () -> operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 0, 20));
        assertEquals(ErrorCode.PARAM_INVALID, pageEx.getErrorCode());
        BizException sizeEx = assertThrows(BizException.class,
                () -> operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 1, 101));
        assertEquals(ErrorCode.PARAM_INVALID, sizeEx.getErrorCode());
        BizException sizeZeroEx = assertThrows(BizException.class,
                () -> operationLogService.pageByStudent(student.getId(), teacher.getId(), null, 1, 0));
        assertEquals(ErrorCode.PARAM_INVALID, sizeZeroEx.getErrorCode());
    }

    @Test
    void pageByStudentRejectsMissingOrCrossTeacherStudent() {
        Teacher teacherA = createTeacher("13920000004", "周老师");
        Teacher teacherB = createTeacher("13920000005", "吴老师");
        Student studentA = createStudent(teacherA.getId(), "学生丁");
        insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.STUDENT, studentA.getId(),
                OperationAction.STUDENT_PAUSE, "ACTIVE", "PAUSED", "", null, SourceClient.WEB_ADMIN, BASE);

        // 跨教师访问：记录本身存在，但学生不归属 teacherB → 40401
        BizException crossEx = assertThrows(BizException.class,
                () -> operationLogService.pageByStudent(studentA.getId(), teacherB.getId(), null, 1, 20));
        assertEquals(ErrorCode.NOT_FOUND, crossEx.getErrorCode());
        assertEquals(40401, crossEx.getErrorCode().getCode());
        assertEquals("学生不存在", crossEx.getMessage());

        // 学生不存在 → 40401
        BizException missingEx = assertThrows(BizException.class,
                () -> operationLogService.pageByStudent(999999999L, teacherA.getId(), null, 1, 20));
        assertEquals(ErrorCode.NOT_FOUND, missingEx.getErrorCode());
    }

    // ------------------------------------------------------------------ listByObject（Service）

    @Test
    void listByObjectReturnsDescLogsScopedToTeacher() {
        Teacher teacherA = createTeacher("13920000006", "郑老师");
        Teacher teacherB = createTeacher("13920000007", "冯老师");
        Student student = createStudent(teacherA.getId(), "学生戊");

        Long oldLog = insertLog(teacherA.getId(), student.getId(), OperationObjectType.LESSON, 500L,
                OperationAction.LESSON_CREATE, null, "PENDING", "新增排课", null, SourceClient.WEB_ADMIN, BASE);
        Long newLog = insertLog(teacherA.getId(), student.getId(), OperationObjectType.LESSON, 500L,
                OperationAction.LESSON_COMPLETE, "PENDING", "COMPLETED", "完成", "{\"actualMinutes\":90}",
                SourceClient.WEB_WORKBENCH, BASE.plusMinutes(5));
        // 干扰：同教师其他对象、其他教师同 objectId
        insertLog(teacherA.getId(), student.getId(), OperationObjectType.LESSON, 501L,
                OperationAction.LESSON_COMPLETE, "PENDING", "COMPLETED", "其他课次", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(10));
        Long otherTeacherLog = insertLog(teacherB.getId(), student.getId(), OperationObjectType.LESSON, 500L,
                OperationAction.LESSON_COMPLETE, "PENDING", "COMPLETED", "他人", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(20));

        List<OperationLogVO> logs = operationLogService.listByObject(OperationObjectType.LESSON, 500L, teacherA.getId());
        assertEquals(2, logs.size());
        assertEquals(List.of(newLog, oldLog), logs.stream().map(OperationLogVO::id).toList());
        assertTrue(logs.stream().allMatch(vo -> Long.valueOf(500L).equals(vo.objectId())));
        assertTrue(logs.stream().allMatch(vo -> "郑老师".equals(vo.actorName())));
        assertEquals("完成", logs.get(0).actionLabel());
        assertEquals("待上课", logs.get(0).fromStatusLabel());
        assertEquals("已完成", logs.get(0).toStatusLabel());
        assertEquals(Integer.valueOf(90), logs.get(0).extra().get("actualMinutes"));

        // 其他教师视角只看到自己的记录
        List<OperationLogVO> otherLogs =
                operationLogService.listByObject(OperationObjectType.LESSON, 500L, teacherB.getId());
        assertEquals(1, otherLogs.size());
        assertEquals(otherTeacherLog, otherLogs.get(0).id());
        assertEquals("冯老师", otherLogs.get(0).actorName());

        // 对象类型不匹配 / 无记录 → 空列表
        assertTrue(operationLogService.listByObject(OperationObjectType.BILL, 500L, teacherA.getId()).isEmpty());
        assertTrue(operationLogService.listByObject(OperationObjectType.LESSON, 502L, teacherA.getId()).isEmpty());
    }

    // ------------------------------------------------------------------ HTTP API

    @Test
    void studentOperationLogsApiReturnsPageResultAndIsolatesTeacher() throws Exception {
        Teacher teacherA = createTeacher("13920000010", "王老师");
        Teacher teacherB = createTeacher("13920000011", "李老师");
        Student studentA = createStudent(teacherA.getId(), "学生己");
        Student studentB = createStudent(teacherB.getId(), "学生庚");

        Long pauseLog = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.STUDENT, studentA.getId(),
                OperationAction.STUDENT_PAUSE, "ACTIVE", "PAUSED", "暂停备注", null,
                SourceClient.WEB_WORKBENCH, BASE);
        Long paidLog = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.BILL, 601L,
                OperationAction.BILL_MARK_PAID, "UNPAID", "PAID", "收款",
                "{\"originalPaidDate\":\"2026-12-28\"}", SourceClient.WEB_ADMIN, BASE.plusMinutes(1));
        Long createLog = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.LESSON, 701L,
                OperationAction.LESSON_CREATE, null, "PENDING", "新增排课", null,
                SourceClient.MINIAPP, BASE.plusMinutes(2));
        Long att1 = insertAttachment(teacherA.getId(), paidLog, "/uploads/2026/12/x1.png");
        Long att2 = insertAttachment(teacherA.getId(), paidLog, "/uploads/2026/12/x2.png");

        // 干扰：其他教师写入同一 student_id 的记录、其他学生记录
        insertLog(teacherB.getId(), studentA.getId(), OperationObjectType.STUDENT, studentA.getId(),
                OperationAction.STUDENT_CLOSE, "ACTIVE", "CLOSED", "他人记录", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(5));
        insertLog(teacherB.getId(), studentB.getId(), OperationObjectType.STUDENT, studentB.getId(),
                OperationAction.STUDENT_CLOSE, "ACTIVE", "CLOSED", "", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(6));

        String url = "/api/students/" + studentA.getId() + "/operation-logs";

        // 默认分页：全部 3 条，倒序
        mockMvc.perform(post(url).header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.list.length()").value(3))
                // list[0]：LESSON_CREATE
                .andExpect(jsonPath("$.data.list[0].id").value(createLog.intValue()))
                .andExpect(jsonPath("$.data.list[0].objectType").value("LESSON"))
                .andExpect(jsonPath("$.data.list[0].objectTypeLabel").value("课次"))
                .andExpect(jsonPath("$.data.list[0].objectId").value(701))
                .andExpect(jsonPath("$.data.list[0].action").value("LESSON_CREATE"))
                .andExpect(jsonPath("$.data.list[0].actionLabel").value("新增排课"))
                .andExpect(jsonPath("$.data.list[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.list[0].toStatusLabel").value("待上课"))
                .andExpect(jsonPath("$.data.list[0].remark").value("新增排课"))
                .andExpect(jsonPath("$.data.list[0].attachments.length()").value(0))
                .andExpect(jsonPath("$.data.list[0].actorId").value(teacherA.getId().intValue()))
                .andExpect(jsonPath("$.data.list[0].actorName").value("王老师"))
                .andExpect(jsonPath("$.data.list[0].sourceClient").value("miniapp"))
                .andExpect(jsonPath("$.data.list[0].sourceClientLabel").value("小程序"))
                .andExpect(jsonPath("$.data.list[0].createdAt").value("2026-12-01 10:02:00"))
                // list[1]：BILL_MARK_PAID + extra + 2 张附件
                .andExpect(jsonPath("$.data.list[1].id").value(paidLog.intValue()))
                .andExpect(jsonPath("$.data.list[1].objectTypeLabel").value("收费单"))
                .andExpect(jsonPath("$.data.list[1].actionLabel").value("标记已收"))
                .andExpect(jsonPath("$.data.list[1].fromStatusLabel").value("未收"))
                .andExpect(jsonPath("$.data.list[1].toStatusLabel").value("已收"))
                .andExpect(jsonPath("$.data.list[1].extra.originalPaidDate").value("2026-12-28"))
                .andExpect(jsonPath("$.data.list[1].attachments.length()").value(2))
                .andExpect(jsonPath("$.data.list[1].attachments[0].id").value(att1.intValue()))
                .andExpect(jsonPath("$.data.list[1].attachments[0].url").value(org.hamcrest.Matchers.startsWith("/uploads/2026/12/x1.png?exp=")))
                .andExpect(jsonPath("$.data.list[1].attachments[1].id").value(att2.intValue()))
                .andExpect(jsonPath("$.data.list[1].attachments[1].url").value(org.hamcrest.Matchers.startsWith("/uploads/2026/12/x2.png?exp=")))
                // list[2]：STUDENT_PAUSE
                .andExpect(jsonPath("$.data.list[2].id").value(pauseLog.intValue()))
                .andExpect(jsonPath("$.data.list[2].objectTypeLabel").value("学生"))
                .andExpect(jsonPath("$.data.list[2].actionLabel").value("暂停"))
                .andExpect(jsonPath("$.data.list[2].remark").value("暂停备注"))
                .andExpect(jsonPath("$.data.list[2].sourceClientLabel").value("Web 工作台"));

        // objectType 过滤
        mockMvc.perform(post(url).header("X-Source-Client", "web-admin").param("objectType", "LESSON").header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].action").value("LESSON_CREATE"));

        // 分页参数：page=2&size=2 → 第 2 页仅剩 1 条（最旧的一条 STUDENT_PAUSE）
        mockMvc.perform(post(url).header("X-Source-Client", "web-admin").param("page", "2").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(pauseLog.intValue()));

        // 非法 objectType → 40001，且带字段级 fieldErrors
        mockMvc.perform(post(url).header("X-Source-Client", "web-admin").param("objectType", "UNKNOWN").header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[0].field").value("objectType"));

        // 跨教师访问：40401（与不存在不区分）
        mockMvc.perform(post(url).header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(teacherB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value("学生不存在"));

        // 学生不存在：40401
        mockMvc.perform(post("/api/students/999999999/operation-logs").header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));

        // 无令牌：HTTP 401 + 40101
        MvcResult unauthorized = mockMvc.perform(post(url).header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101))
                .andReturn();
        assertEquals(401, unauthorized.getResponse().getStatus());
        assertTrue(unauthorized.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("40101"));
    }

    // ------------------------------------------------------------------ pageGlobal（Service）

    @Test
    void pageGlobalReturnsOwnLogsAcrossStudentsWithFilters() {
        Teacher teacherA = createTeacher("13920000020", "王老师");
        Teacher teacherB = createTeacher("13920000021", "李老师");
        Student studentA = createStudent(teacherA.getId(), "学生甲");
        Student studentA2 = createStudent(teacherA.getId(), "学生乙");
        Student studentB = createStudent(teacherB.getId(), "学生丙");

        Long l1 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.LESSON, 101L,
                OperationAction.LESSON_CREATE, null, "PENDING", "新增排课", null,
                SourceClient.WEB_ADMIN, BASE);
        Long l2 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.BILL, 201L,
                OperationAction.BILL_MARK_PAID, "UNPAID", "PAID", "收款 100%", "{\"paidDate\":\"2026-12-02\"}",
                SourceClient.WEB_ADMIN, BASE.plusMinutes(1));
        Long l3 = insertLog(teacherA.getId(), studentA2.getId(), OperationObjectType.STUDENT, studentA2.getId(),
                OperationAction.STUDENT_PAUSE, "ACTIVE", "PAUSED", "家长要求暂停", null,
                SourceClient.WEB_WORKBENCH, BASE.plusMinutes(2));
        Long l4 = insertLog(teacherA.getId(), studentA2.getId(), OperationObjectType.STUDENT, studentA2.getId(),
                OperationAction.STUDENT_PRICE_UPDATE, null, null, "",
                "{\"originalUnitPrice\":20000,\"newUnitPrice\":22000}", SourceClient.MINIAPP, BASE.plusMinutes(3));
        // 干扰：其他教师记录
        insertLog(teacherB.getId(), studentB.getId(), OperationObjectType.STUDENT, studentB.getId(),
                OperationAction.STUDENT_CLOSE, "ACTIVE", "CLOSED", "他人记录", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(4));
        // trace_id 已落库
        OperationLog traceRow = operationLogMapper.selectById(l2);
        traceRow.setTraceId("trace-abc");
        operationLogMapper.updateById(traceRow);

        OperationLogService.OperationLogQuery all = new OperationLogService.OperationLogQuery(
                teacherA.getId(), null, null, null, null, null, null, null, null, 1, 20);
        PageResult<OperationLogVO> result = operationLogService.pageGlobal(all);
        assertEquals(4L, result.total());
        assertEquals(List.of(l4, l3, l2, l1), result.list().stream().map(OperationLogVO::id).toList());
        assertEquals("学生甲", result.list().get(2).studentName());
        assertEquals(studentA.getId(), result.list().get(2).studentId());
        assertEquals("trace-abc", result.list().get(2).traceId());
        assertEquals("学生乙", result.list().get(0).studentName());
        assertEquals("改单价", result.list().get(0).actionLabel());
        assertEquals(20000, result.list().get(0).extra().get("originalUnitPrice"));
        assertEquals(22000, result.list().get(0).extra().get("newUnitPrice"));

        // 组合筛选：学生 + 对象类型 + 来源端 + 时间范围
        PageResult<OperationLogVO> filtered = operationLogService.pageGlobal(
                new OperationLogService.OperationLogQuery(teacherA.getId(), studentA.getId(),
                        OperationObjectType.BILL, null, SourceClient.WEB_ADMIN, null,
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1), null, 1, 20));
        assertEquals(1L, filtered.total());
        assertEquals(l2, filtered.list().get(0).id());

        // 动作筛选 + 备注关键字（% 按字面量转义）
        PageResult<OperationLogVO> byKeyword = operationLogService.pageGlobal(
                new OperationLogService.OperationLogQuery(teacherA.getId(), null, null,
                        OperationAction.BILL_MARK_PAID, null, null, null, null, "100%", 1, 20));
        assertEquals(1L, byKeyword.total());
        assertEquals(l2, byKeyword.list().get(0).id());

        // 分页
        PageResult<OperationLogVO> page2 = operationLogService.pageGlobal(
                new OperationLogService.OperationLogQuery(teacherA.getId(), null, null,
                        null, null, null, null, null, null, 2, 2));
        assertEquals(4L, page2.total());
        assertEquals(List.of(l2, l1), page2.list().stream().map(OperationLogVO::id).toList());

        // 非法分页
        BizException sizeEx = assertThrows(BizException.class, () -> operationLogService.pageGlobal(
                new OperationLogService.OperationLogQuery(teacherA.getId(), null, null,
                        null, null, null, null, null, null, 1, 101)));
        assertEquals(ErrorCode.PARAM_INVALID, sizeEx.getErrorCode());
    }

    // ------------------------------------------------------------------ HTTP API：全局查询

    @Test
    void globalOperationLogsApiFiltersAndIsolatesTeacher() throws Exception {
        Teacher teacherA = createTeacher("13920000030", "王老师");
        Teacher teacherB = createTeacher("13920000031", "李老师");
        Student studentA = createStudent(teacherA.getId(), "学生甲");
        Student studentB = createStudent(teacherB.getId(), "学生乙");

        Long l1 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.LESSON, 101L,
                OperationAction.LESSON_CREATE, null, "PENDING", "新增排课", null,
                SourceClient.WEB_ADMIN, BASE);
        Long l2 = insertLog(teacherA.getId(), studentA.getId(), OperationObjectType.BILL, 201L,
                OperationAction.BILL_MARK_PAID, "UNPAID", "PAID", "收款", null,
                SourceClient.WEB_WORKBENCH, BASE.plusMinutes(1));
        insertLog(teacherB.getId(), studentB.getId(), OperationObjectType.STUDENT, studentB.getId(),
                OperationAction.STUDENT_CLOSE, "ACTIVE", "CLOSED", "他人记录", null,
                SourceClient.WEB_ADMIN, BASE.plusMinutes(2));

        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin")
                        .param("studentId", String.valueOf(studentA.getId()))
                        .param("action", "BILL_MARK_PAID")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(l2.intValue()))
                .andExpect(jsonPath("$.data.list[0].studentName").value("学生甲"))
                .andExpect(jsonPath("$.data.list[0].actionLabel").value("标记已收"));

        // 默认无筛选：仅本人 2 条，倒序
        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].id").value(l2.intValue()))
                .andExpect(jsonPath("$.data.list[1].id").value(l1.intValue()));

        // 指定他人学生 ID 也只返回本人可见数据（不泄露）
        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin").param("studentId", String.valueOf(studentB.getId()))
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0));

        // 非法动作 / 来源端 / 分页 → 40001 字段级错误
        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin").param("action", "UNKNOWN")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[0].field").value("action"));
        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin").param("size", "101")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));

        // 无令牌 → 401
        mockMvc.perform(post("/api/operation-logs").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ------------------------------------------------------------------ helpers

    private String bearer(Teacher teacher) {
        return "Bearer " + jwtTokenProvider.generate(teacher.getId(), teacher.getPhone());
    }

    private Teacher createTeacher(String phone, String name) {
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

    private Long insertLog(Long teacherId, Long studentId, OperationObjectType objectType, Long objectId,
                           OperationAction action, String fromStatus, String toStatus,
                           String remark, String extra, SourceClient sourceClient, LocalDateTime createdAt) {
        OperationLog log = new OperationLog();
        log.setTeacherId(teacherId);
        log.setStudentId(studentId);
        log.setObjectType(objectType.getCode());
        log.setObjectId(objectId);
        log.setAction(action.getCode());
        log.setFromStatus(fromStatus);
        log.setToStatus(toStatus);
        log.setRemark(remark == null ? "" : remark);
        log.setExtra(extra);
        log.setActorId(teacherId);
        log.setSourceClient(sourceClient.getCode());
        log.setCreatedAt(createdAt);
        operationLogMapper.insert(log);
        assertNotNull(log.getId());
        return log.getId();
    }

    private Long insertAttachment(Long teacherId, Long logId, String url) {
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
