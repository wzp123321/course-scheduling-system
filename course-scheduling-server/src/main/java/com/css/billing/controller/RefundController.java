package com.css.billing.controller;

import com.css.billing.dto.RefundMarkRequest;
import com.css.billing.dto.RefundQuery;
import com.css.billing.service.RefundService;
import com.css.billing.vo.RefundDetailVO;
import com.css.billing.vo.RefundListItemVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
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

/**
 * 退费单接口（api-contract.md §10.1–§10.3）。
 */
@RestController
@RequestMapping("/api/refunds")
public class RefundController {

    private final RefundService refundService;

    public RefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @PostMapping
    public ApiResponse<PageResult<RefundListItemVO>> page(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "studentId", required = false) Long studentId,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(refundService.page(teacher.id(), RefundQuery.of(status, studentId, page, size)));
    }

    @PostMapping("/{id}")
    public ApiResponse<RefundDetailVO> detail(@CurrentTeacher LoginTeacher teacher,
                                              @PathVariable("id") Long id) {
        return ApiResponse.ok(refundService.detail(teacher.id(), id));
    }

    @PostMapping("/{id}/mark-refunded")
    public ApiResponse<RefundDetailVO> markRefunded(@CurrentTeacher LoginTeacher teacher,
                                                    SourceClient source,
                                                    @PathVariable("id") Long id,
                                                    @Valid @RequestBody(required = false) RefundMarkRequest req) {
        return ApiResponse.ok(refundService.markRefunded(teacher.id(), source, id, req));
    }
}
