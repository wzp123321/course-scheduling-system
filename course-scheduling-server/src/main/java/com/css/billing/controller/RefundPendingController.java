package com.css.billing.controller;

import com.css.billing.dto.RefundPendingQuery;
import com.css.billing.dto.RefundPendingTransferRequest;
import com.css.billing.service.RefundPendingService;
import com.css.billing.vo.RefundPendingVO;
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
 * 未挂账退款接口（api-contract.md §11.1–§11.2）。
 */
@RestController
@RequestMapping("/api/refund-pendings")
public class RefundPendingController {

    private final RefundPendingService refundPendingService;

    public RefundPendingController(RefundPendingService refundPendingService) {
        this.refundPendingService = refundPendingService;
    }

    @PostMapping
    public ApiResponse<PageResult<RefundPendingVO>> page(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "studentId", required = false) Long studentId,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(refundPendingService.page(teacher.id(),
                RefundPendingQuery.of(status, studentId, page, size)));
    }

    @PostMapping("/{id}/transfer")
    public ApiResponse<RefundPendingVO> transfer(@CurrentTeacher LoginTeacher teacher,
                                                 SourceClient source,
                                                 @PathVariable("id") Long id,
                                                 @Valid @RequestBody(required = false) RefundPendingTransferRequest req) {
        return ApiResponse.ok(refundPendingService.transfer(teacher.id(), source, id, req));
    }
}
