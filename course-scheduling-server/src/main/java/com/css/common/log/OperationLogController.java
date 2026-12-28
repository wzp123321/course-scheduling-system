package com.css.common.log;

import com.css.common.enums.OperationObjectType;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 操作记录查询接口（api-contract.md §5.7）。
 * <p>本类是操作记录唯一公开的 HTTP 端点：GET /api/students/{id}/operation-logs（学生维度合并倒序分页）。
 * 对象维度的操作记录内嵌在课次/收费单/退费单详情中，通过 {@link OperationLogService#listByObject} 获取，不单独暴露 HTTP。</p>
 * <p><b>分工约定</b>：该路径由 common.log 统一提供，学生业务包（student / BE-2a 学生泳道）不得重复实现。
 * 学生存在性与归属校验在 common 内用 OperationLogMapper 自定义 SQL 完成（不依赖 student 业务包），
 * 不存在或跨教师统一 40401。</p>
 */
@RestController
@RequestMapping("/api/students")
public class OperationLogController {

    private final OperationLogService operationLogService;

    public OperationLogController(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    /**
     * 学生维度操作记录：Query objectType 可选（objectType code）、page（默认 1）、size（默认 20，1–100）。
     */
    @PostMapping("/{id}/operation-logs")
    public ApiResponse<PageResult<OperationLogVO>> pageByStudent(
            @CurrentTeacher LoginTeacher teacher,
            @PathVariable("id") Long studentId,
            @RequestParam(value = "objectType", required = false) String objectType,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        OperationObjectType filter = (objectType == null || objectType.isBlank())
                ? null
                : OperationObjectType.of(objectType.trim());
        return ApiResponse.ok(operationLogService.pageByStudent(studentId, teacher.id(), filter, page, size));
    }
}
