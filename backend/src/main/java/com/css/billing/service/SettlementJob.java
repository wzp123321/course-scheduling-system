package com.css.billing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.RefundPending;
import com.css.billing.mapper.BillMapper;
import com.css.billing.vo.SettlementResultVO;
import com.css.common.enums.DeductionState;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.SourceClient;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 月初结算（tasks 6.6 / backend-design §5.2，D8）：上月仍 PENDING 的折价，
 * 学生无次月收费单可挂时逐笔转未挂账退款。不暴露 HTTP。
 */
@Slf4j
@Component
public class SettlementJob {

    private final LessonMapper lessonMapper;
    private final BillMapper billMapper;
    private final RefundPendingService refundPendingService;

    public SettlementJob(LessonMapper lessonMapper, BillMapper billMapper,
                         RefundPendingService refundPendingService) {
        this.lessonMapper = lessonMapper;
        this.billMapper = billMapper;
        this.refundPendingService = refundPendingService;
    }

    /** 每月 1 日 01:00（东八区）扫描上月折价；自身事务保证同类内部调用同样在事务内。 */
    @Scheduled(cron = "0 0 1 1 * ?", zone = "Asia/Shanghai")
    @Transactional(rollbackFor = Exception.class)
    public void runMonthly() {
        YearMonth deductionMonth = DateTimeUtil.currentMonth().minusMonths(1);
        SettlementResultVO result = settleDeductions(deductionMonth);
        log.info("月初结算完成：来源月份={}，扫描={}，生成未挂账退款={}",
                result.deductionMonth(), result.scannedCount(), result.createdCount());
    }

    /** 可指定月份入口（测试直接调用，经 Spring 代理获得事务）。 */
    @Transactional(rollbackFor = Exception.class)
    public SettlementResultVO settleDeductions(YearMonth deductionMonth) {
        if (deductionMonth == null) {
            throw new IllegalArgumentException("deductionMonth 不能为空");
        }
        String deductionMonthStr = MonthUtil.format(deductionMonth);
        String billingMonthStr = MonthUtil.format(deductionMonth.plusMonths(1));

        List<Lesson> pending = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getDeductionState, DeductionState.PENDING.getCode())
                .gt(Lesson::getDeductionAmount, 0)
                .eq(Lesson::getStatus, LessonStatus.PARTIAL.getCode())
                .eq(Lesson::getBelongMonth, deductionMonthStr)
                .orderByAsc(Lesson::getId));

        List<Long> createdIds = new ArrayList<>();
        for (Lesson lesson : pending) {
            // 次月该生已有收费单：正常应在出账时已消费折价，此处仅作防御跳过
            Long billCount = billMapper.selectCount(new LambdaQueryWrapper<Bill>()
                    .eq(Bill::getStudentId, lesson.getStudentId())
                    .eq(Bill::getMonth, billingMonthStr));
            if (billCount != null && billCount > 0) {
                continue;
            }
            String remark = "月初结算：少上折价（来源月份 " + deductionMonthStr + "）转未挂账退款";
            Optional<RefundPending> created = refundPendingService.createForLesson(
                    lesson, SourceClient.SYSTEM, remark);
            created.ifPresent(refundPending -> createdIds.add(refundPending.getId()));
        }
        return new SettlementResultVO(deductionMonthStr, pending.size(), createdIds.size(), createdIds);
    }
}
