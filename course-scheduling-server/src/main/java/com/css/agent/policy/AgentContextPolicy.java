package com.css.agent.policy;

import com.css.agent.context.AgentContextNormalizer;
import com.css.agent.context.AgentPageContext;
import com.css.billing.service.BillService;
import com.css.billing.service.RefundPendingService;
import com.css.billing.service.RefundService;
import com.css.common.security.LoginTeacher;
import com.css.lesson.service.LessonService;
import com.css.student.service.StudentService;
import com.css.subject.service.SubjectService;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 页面上下文策略（design-detail §2.2 / 6.3）：
 * <ul>
 *   <li>只接受 routeName/month/date/subjectId/studentId/lessonId/billId/refundId/refundPendingId，未知字段拒绝（40001）；</li>
 *   <li>routeName 必须在当前区域白名单内（{@link AgentGuideRouteRegistry}）；</li>
 *   <li>month/date 格式严格校验，ID 必须正数；</li>
 *   <li>对象 ID 必须经业务只读查询确认属于当前教师，否则 40401（统一不存在/越权）；</li>
 *   <li>上下文只作线索，不能改变教师身份、金额、状态或工具清单。</li>
 * </ul>
 */
@Component
public class AgentContextPolicy {

    private final AgentGuideRouteRegistry guideRouteRegistry;
    private final AgentContextNormalizer normalizer;
    private final StudentService studentService;
    private final LessonService lessonService;
    private final BillService billService;
    private final RefundService refundService;
    private final RefundPendingService refundPendingService;
    private final SubjectService subjectService;

    public AgentContextPolicy(AgentGuideRouteRegistry guideRouteRegistry,
                              AgentContextNormalizer normalizer,
                              StudentService studentService,
                              LessonService lessonService,
                              BillService billService,
                              RefundService refundService,
                              RefundPendingService refundPendingService,
                              SubjectService subjectService) {
        this.guideRouteRegistry = guideRouteRegistry;
        this.normalizer = normalizer;
        this.studentService = studentService;
        this.lessonService = lessonService;
        this.billService = billService;
        this.refundService = refundService;
        this.refundPendingService = refundPendingService;
        this.subjectService = subjectService;
    }

    /**
     * 归一化并校验上下文（同步，只做只读查询，不写业务表/操作日志）。
     *
     * @return 归一化后的上下文（非 null，空上下文返回空对象）
     * @throws com.css.common.web.BizException 40001（语法/白名单/未知字段）或 40401（对象不存在/非当前教师）
     */
    public AgentPageContext normalize(LoginTeacher teacher, AgentArea area, AgentPageContext raw, LocalDateTime now) {
        if (teacher == null || teacher.id() == null) {
            throw new IllegalArgumentException("teacher 不能为空");
        }
        if (area == null) {
            throw new IllegalArgumentException("area 不能为空");
        }
        AgentPageContext ctx;
        try {
            ctx = normalizer.normalizeSyntax(raw, area, guideRouteRegistry);
        } catch (IllegalArgumentException ex) {
            throw com.css.common.web.BizException.param("context", ex.getMessage());
        }
        Long teacherId = teacher.id();
        // 每个存在的对象 ID 都重新确认归属；任一失败即整体拒绝（不保留部分上下文）。
        if (ctx.getSubjectId() != null) {
            subjectService.getEnabledOrThrow(ctx.getSubjectId());
        }
        if (ctx.getStudentId() != null) {
            studentService.assertOwned(teacherId, ctx.getStudentId());
        }
        if (ctx.getLessonId() != null) {
            lessonService.assertOwned(teacherId, ctx.getLessonId());
        }
        if (ctx.getBillId() != null) {
            billService.assertOwned(teacherId, ctx.getBillId());
        }
        if (ctx.getRefundId() != null) {
            refundService.assertOwned(teacherId, ctx.getRefundId());
        }
        if (ctx.getRefundPendingId() != null) {
            refundPendingService.assertOwned(teacherId, ctx.getRefundPendingId());
        }
        return ctx;
    }

    /** 便捷重载：无时间参数。 */
    public AgentPageContext normalize(LoginTeacher teacher, AgentArea area, AgentPageContext raw) {
        return normalize(teacher, area, raw, LocalDateTime.now());
    }
}
