package com.css.agent.action;

import com.css.agent.action.payload.BillMarkPaidPayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentBillPreviewItemVO;
import com.css.agent.vo.AgentBillPreviewVO;
import com.css.agent.vo.AgentFieldChangeVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.agent.vo.AgentResultObjectVO;
import com.css.billing.dto.BillMarkPaidRequest;
import com.css.billing.service.BillService;
import com.css.billing.vo.BillDetailVO;
import com.css.billing.vo.BillItemVO;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 收费单标记已收：金额/收款日期只由服务端读取与计算，payload 不含金额。 */
@Component
public class BillActionDefinition implements ExecutableActionDefinition<BillMarkPaidPayload> {

    private final BillService billService;

    public BillActionDefinition(BillService billService) {
        this.billService = billService;
    }

    @Override
    public ActionKind kind() {
        return ActionKind.BILL_MARK_PAID;
    }

    @Override
    public Set<AgentArea> areas() {
        return Set.of(AgentArea.ADMIN);
    }

    @Override
    public Class<BillMarkPaidPayload> payloadType() {
        return BillMarkPaidPayload.class;
    }

    @Override
    public ActionTarget target(BillMarkPaidPayload p) {
        return new ActionTarget("BILL", p.billId());
    }

    @Override
    public BillMarkPaidPayload resolveForExecution(BillMarkPaidPayload p, LocalDateTime now) {
        if (p.paidDate() == null || p.paidDate().isBlank()) {
            return new BillMarkPaidPayload(p.billId(), now.toLocalDate().toString(), true);
        }
        return p;
    }

    private static String effectivePaidDate(BillMarkPaidPayload p, AgentActionPreviewContext ctx) {
        return p.paidDate() == null || p.paidDate().isBlank() ? ctx.getToday().toString() : p.paidDate();
    }

    private static LocalDate parseDate(String text, String field) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            throw BizException.param(field, "日期格式非法，须为 YYYY-MM-DD");
        }
    }

    @Override
    public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, BillMarkPaidPayload p) {
        BillDetailVO detail = billService.detail(ctx.getTeacherId(), p.billId());
        if (!"UNPAID".equals(detail.status())) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅未收收费单可标记已收");
        }
        String paidDateText = effectivePaidDate(p, ctx);
        LocalDate paidDate = parseDate(paidDateText, "paidDate");
        if (paidDate.isAfter(ctx.getToday())) {
            throw BizException.param("paidDate", "收款日期不得晚于今天");
        }
        boolean defaulted = p.paidDateDefaulted() || p.paidDate() == null || p.paidDate().isBlank();
        int itemsSubtotal = 0;
        List<AgentBillPreviewItemVO> items = new ArrayList<>();
        for (BillItemVO item : detail.items() == null ? List.<BillItemVO>of() : detail.items()) {
            int subtotal = item.subtotal() == null ? 0 : item.subtotal();
            itemsSubtotal += subtotal;
            items.add(AgentBillPreviewItemVO.builder().itemType(item.itemType()).sourceMonth(item.sourceMonth())
                    .lessonCount(item.lessonCount()).unitPrice(item.unitPrice()).subtotal(subtotal).build());
        }
        int deductionTotal = detail.deductionTotal() == null ? 0 : detail.deductionTotal();
        int totalAmount = detail.totalAmount() == null ? 0 : detail.totalAmount();
        AgentBillPreviewVO bill = AgentBillPreviewVO.builder()
                .billId(detail.id()).studentId(detail.studentId()).studentName(detail.studentName())
                .month(detail.month()).itemsSubtotal(itemsSubtotal).deductionTotal(deductionTotal)
                .totalAmount(totalAmount).beforeStatus(detail.status()).beforeStatusLabel(detail.statusLabel())
                .afterStatus("PAID").afterStatusLabel("已收").paidDate(paidDateText).paidDateDefaulted(defaulted)
                .items(items).build();
        List<AgentFieldChangeVO> changes = new ArrayList<>();
        changes.add(new AgentFieldChangeVO("status", "收费单状态", detail.statusLabel(), "已收"));
        changes.add(new AgentFieldChangeVO("paidDate", "收款日期",
                detail.paidDate() == null ? null : detail.paidDate().toString(), paidDateText));
        if (defaulted) {
            changes.add(new AgentFieldChangeVO("paidDateDefaulted", "收款日期默认",
                    null, "未指定，按服务端当天 " + paidDateText));
        }
        List<AgentImpactVO> impacts = new ArrayList<>();
        impacts.add(AgentImpactVO.builder().type("STATUS").label("收费单状态")
                .description("状态由未收变更为已收").studentId(detail.studentId()).studentName(detail.studentName())
                .month(detail.month()).build());
        impacts.add(AgentImpactVO.builder().type("AMOUNT").label("收费金额")
                .description("收费金额由服务端按当前账单明细计算，确认时不可修改").studentId(detail.studentId())
                .studentName(detail.studentName()).month(detail.month()).amountCents(totalAmount).build());
        impacts.add(AgentImpactVO.builder().type("PAID_DATE").label("收款日期")
                .description("收款日期：" + paidDateText + (defaulted ? "（未指定，默认服务端当天）" : ""))
                .studentId(detail.studentId()).studentName(detail.studentName()).month(detail.month()).build());
        List<String> warnings = new ArrayList<>();
        if (defaulted) {
            warnings.add("未指定收款日期，已按服务端当天 " + paidDateText + " 预览；跨日后需重新预览");
        }
        return AgentActionPreviewVO.builder().title("标记收费单已收")
                .summary("将把 " + detail.studentName() + " " + detail.month() + " 的收费单标记为已收，金额 "
                        + totalAmount + " 分，收款日期 " + paidDateText)
                .targetType("BILL").targetId(detail.id()).targetLabel("收费单 #" + detail.id() + " · " + detail.studentName()
                        + " · " + detail.month())
                .changes(changes).impacts(impacts).warnings(warnings).bill(bill).build();
    }

    @Override
    public ActionBusinessResult execute(AgentActionExecutionContext ctx, BillMarkPaidPayload p) {
        String paidDateText = p.paidDate();
        if (paidDateText == null || paidDateText.isBlank()) {
            paidDateText = ctx.getNow().toLocalDate().toString();
        }
        BillDetailVO detail = billService.markPaid(ctx.getTeacherId(), ctx.getSource(), p.billId(),
                new BillMarkPaidRequest(LocalDate.parse(paidDateText), null, null));
        return ActionBusinessResult.success(detail);
    }

    @Override
    public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, BillMarkPaidPayload p) {
        BillDetailVO detail = (BillDetailVO) businessResult;
        List<AgentResultFieldVO> fields = new ArrayList<>();
        fields.add(new AgentResultFieldVO("收费单ID", String.valueOf(detail.id())));
        fields.add(new AgentResultFieldVO("状态", detail.statusLabel()));
        fields.add(new AgentResultFieldVO("收款日期", detail.paidDate() == null ? "" : detail.paidDate().toString()));
        fields.add(new AgentResultFieldVO("收费金额", detail.totalAmount() + " 分"));
        return AgentActionResultVO.builder().summary("已将收费单 #" + detail.id() + " 标记为已收")
                .fields(fields)
                .objects(List.of(new AgentResultObjectVO("BILL", detail.id(),
                        "收费单 #" + detail.id() + " · " + detail.studentName() + " · " + detail.month())))
                .build();
    }
}
