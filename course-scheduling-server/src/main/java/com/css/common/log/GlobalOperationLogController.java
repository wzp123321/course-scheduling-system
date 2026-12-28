package com.css.common.log;

import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.BizException;
import com.css.common.web.PageResult;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 全局操作记录查询端点：GET /api/operation-logs（api-contract.md §5.7a）。
 * <p>教师 ID 只从登录态取，所有筛选条件均可空；与学生维度端点共用 {@link OperationLogService} 的组装口径。</p>
 */
@RestController
@RequestMapping("/api/operation-logs")
public class GlobalOperationLogController {

    private final OperationLogService operationLogService;

    public GlobalOperationLogController(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @PostMapping
    public ApiResponse<PageResult<OperationLogVO>> pageGlobal(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "studentId", required = false) Long studentId,
            @RequestParam(value = "objectType", required = false) String objectType,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "sourceClient", required = false) String sourceClient,
            @RequestParam(value = "actorId", required = false) Long actorId,
            @RequestParam(value = "fromDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(value = "toDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw BizException.param("toDate", "结束日期不能早于开始日期");
        }
        OperationLogService.OperationLogQuery query = new OperationLogService.OperationLogQuery(
                teacher.id(), studentId, objectTypeOf(objectType), actionOf(action), sourceClientOf(sourceClient),
                actorId, fromDate, toDate, keyword, page, size);
        return ApiResponse.ok(operationLogService.pageGlobal(query));
    }

    private static OperationObjectType objectTypeOf(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return OperationObjectType.of(code.trim());
    }

    private static OperationAction actionOf(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        try {
            return OperationAction.of(code.trim());
        } catch (BizException ex) {
            throw BizException.param("action", "非法的操作动作: " + code);
        }
    }

    private static SourceClient sourceClientOf(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        try {
            return SourceClient.of(code.trim());
        } catch (BizException ex) {
            throw BizException.param("sourceClient", "非法的来源端: " + code);
        }
    }
}
