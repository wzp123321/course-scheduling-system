package com.css.billing.controller;

import com.css.billing.dto.BillMarkPaidRequest;
import com.css.billing.dto.BillQuery;
import com.css.billing.dto.BillRevokeRequest;
import com.css.billing.service.BillService;
import com.css.billing.vo.BillDetailVO;
import com.css.billing.vo.BillListItemVO;
import com.css.billing.vo.BillPaidMonthVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.util.MonthUtil;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * 收费单接口（api-contract.md §9.1–§9.4）。教师身份只取自 JWT，写请求来源端由过滤器统一校验。
 */
@RestController
@RequestMapping("/api/bills")
public class BillController {

    private final BillService billService;

    public BillController(BillService billService) {
        this.billService = billService;
    }

    @PostMapping
    public ApiResponse<PageResult<BillListItemVO>> page(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "studentId", required = false) Long studentId,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(billService.page(teacher.id(),
                BillQuery.of(month, studentId, status, keyword, page, size)));
    }

    /**
     * 收款月已收列表：静态路径 /paid-month 优先于 /{id}；month 空取服务端当月，非法格式由 MonthUtil 抛 40002。
     */
    @PostMapping("/paid-month")
    public ApiResponse<BillPaidMonthVO> paidMonth(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        YearMonth targetMonth = month == null || month.isBlank() ? null : MonthUtil.parseMonth(month.trim());
        return ApiResponse.ok(billService.paidMonth(teacher.id(), targetMonth, page, size));
    }

    @PostMapping("/{id}")
    public ApiResponse<BillDetailVO> detail(@CurrentTeacher LoginTeacher teacher,
                                            @PathVariable("id") Long id) {
        return ApiResponse.ok(billService.detail(teacher.id(), id));
    }

    @PostMapping("/{id}/mark-paid")
    public ApiResponse<BillDetailVO> markPaid(@CurrentTeacher LoginTeacher teacher,
                                              SourceClient source,
                                              @PathVariable("id") Long id,
                                              @Valid @RequestBody(required = false) BillMarkPaidRequest req) {
        return ApiResponse.ok(billService.markPaid(teacher.id(), source, id, req));
    }

    @PostMapping("/{id}/revoke-paid")
    public ApiResponse<BillDetailVO> revokePaid(@CurrentTeacher LoginTeacher teacher,
                                                SourceClient source,
                                                @PathVariable("id") Long id,
                                                @Valid @RequestBody(required = false) BillRevokeRequest req) {
        return ApiResponse.ok(billService.revokePaid(teacher.id(), source, id, req));
    }
}
