package com.css.agent.policy;

import com.css.agent.context.AgentContextNormalizer;
import com.css.agent.context.AgentPageContext;
import com.css.billing.service.BillService;
import com.css.billing.service.RefundPendingService;
import com.css.billing.service.RefundService;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import com.css.lesson.service.LessonService;
import com.css.student.service.StudentService;
import com.css.subject.service.SubjectService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 页面上下文策略（tasks 3.5）：未知字段/routeName 白名单/格式/正数 ID/对象归属 40401。
 */
class AgentContextPolicyTest {

    private final StudentService studentService = mock(StudentService.class);
    private final LessonService lessonService = mock(LessonService.class);
    private final BillService billService = mock(BillService.class);
    private final RefundService refundService = mock(RefundService.class);
    private final RefundPendingService refundPendingService = mock(RefundPendingService.class);
    private final SubjectService subjectService = mock(SubjectService.class);
    private final AgentContextPolicy policy;

    AgentContextPolicyTest() {
        policy = new AgentContextPolicy(new AgentGuideRouteRegistry(), new AgentContextNormalizer(), studentService,
                lessonService, billService, refundService, refundPendingService, subjectService);
    }

    private final LoginTeacher teacher = new LoginTeacher(101L, "13800000001");
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 20, 10, 0);

    @Test
    void validContextIsNormalizedAndEveryReferenceIsOwnershipChecked() {
        AgentPageContext raw = new AgentPageContext();
        raw.setRouteName(" admin-students ");
        raw.setMonth(" 2026-12 ");
        raw.setDate("2026-12-20");
        raw.setStudentId(1L);
        raw.setLessonId(2L);
        raw.setBillId(3L);
        raw.setRefundId(4L);
        raw.setRefundPendingId(5L);
        raw.setSubjectId(6L);
        AgentPageContext normalized = policy.normalize(teacher, AgentArea.ADMIN, raw, now);
        assertEquals("admin-students", normalized.getRouteName());
        assertEquals("2026-12", normalized.getMonth());
        assertTrue(normalized.unknownFields().isEmpty());
        verify(studentService).assertOwned(101L, 1L);
        verify(lessonService).assertOwned(101L, 2L);
        verify(billService).assertOwned(101L, 3L);
        verify(refundService).assertOwned(101L, 4L);
        verify(refundPendingService).assertOwned(101L, 5L);
        verify(subjectService).getEnabledOrThrow(6L);
    }

    @Test
    void nullContextBecomesEmptyNonNullContext() {
        AgentPageContext normalized = policy.normalize(teacher, AgentArea.WORKBENCH, null, now);
        assertTrue(normalized.isEmpty());
        verify(studentService, never()).assertOwned(101L, null);
    }

    @Test
    void unknownFieldIsRejectedAs40001() {
        AgentPageContext raw = new AgentPageContext();
        raw.captureUnknown("teacherId", 99);
        BizException ex = assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, raw, now));
        assertEquals(40001, ex.getErrorCode().getCode());
    }

    @Test
    void routeNameMustBelongToCurrentArea() {
        AgentPageContext raw = new AgentPageContext();
        raw.setRouteName("workbench-home");
        BizException ex = assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, raw, now));
        assertEquals(40001, ex.getErrorCode().getCode());

        AgentPageContext arbitrary = new AgentPageContext();
        arbitrary.setRouteName("/admin/students?x=1");
        assertEquals(40001, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, arbitrary, now)).getErrorCode().getCode());
    }

    @Test
    void invalidFormatsAndNonPositiveIdsAreRejected() {
        AgentPageContext badMonth = new AgentPageContext();
        badMonth.setMonth("2026-13");
        assertEquals(40001, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, badMonth, now)).getErrorCode().getCode());

        AgentPageContext badDate = new AgentPageContext();
        badDate.setDate("2026-02-30");
        assertEquals(40001, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, badDate, now)).getErrorCode().getCode());

        AgentPageContext negative = new AgentPageContext();
        negative.setStudentId(-1L);
        assertEquals(40001, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, negative, now)).getErrorCode().getCode());
        verify(studentService, never()).assertOwned(101L, -1L);
    }

    @Test
    void staleOrCrossTeacherReferenceIsRejectedWithNotFound() {
        doThrow(BizException.notFound("学生")).when(studentService).assertOwned(101L, 88L);
        AgentPageContext raw = new AgentPageContext();
        raw.setStudentId(88L);
        BizException ex = assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, raw, now));
        assertEquals(40401, ex.getErrorCode().getCode());

        doThrow(BizException.notFound("课次")).when(lessonService).assertOwned(101L, 77L);
        AgentPageContext lesson = new AgentPageContext();
        lesson.setLessonId(77L);
        assertEquals(40401, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.ADMIN, lesson, now)).getErrorCode().getCode());

        doThrow(BizException.notFound("收费单")).when(billService).assertOwned(101L, 66L);
        AgentPageContext bill = new AgentPageContext();
        bill.setBillId(66L);
        assertEquals(40401, assertThrows(BizException.class,
                () -> policy.normalize(teacher, AgentArea.WORKBENCH, bill, now)).getErrorCode().getCode());
    }

    @Test
    void areaPolicyParsesAndAuthorizesByArea() {
        AgentAreaPolicy areaPolicy = new AgentAreaPolicy();
        assertEquals(AgentArea.ADMIN, areaPolicy.parse("admin"));
        assertEquals(AgentArea.WORKBENCH, areaPolicy.parse("workbench"));
        assertEquals(40001, assertThrows(BizException.class, () -> areaPolicy.parse("ADMIN")).getErrorCode().getCode());
        assertEquals(null, areaPolicy.parseNullable(null));
        assertEquals("workbench", AgentArea.WORKBENCH.code());
    }
}
