package com.css.student.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentImportRequest;
import com.css.student.dto.StudentPriceUpdateRequest;
import com.css.student.dto.StudentQuery;
import com.css.student.dto.StudentReopenRequest;
import com.css.student.dto.StudentStateRequest;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.service.StudentDeleteService;
import com.css.student.service.StudentService;
import com.css.student.service.StudentStateService;
import com.css.student.vo.StudentImportResultVO;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import com.css.student.vo.StudentStateResultVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生档案与状态接口（api-contract.md §5.1–§5.6）：
 * 列表、新增（含分学科收费标准）、编辑档案、详情、改单价，以及结课 / 暂停 / 恢复 / 退课 / 复课。
 * 教师身份只取自令牌（@CurrentTeacher）。
 * <p>写请求的 X-Source-Client 由 SourceClientFilter 统一校验（缺失/非法 → 40003）；
 * 档案类接口按契约不写操作记录，状态操作（§5.6）写学生主记录与联动记录。</p>
 * <p>GET /api/students/{id}/operation-logs 由 common.log 的 OperationLogController 提供，此处不重复映射。</p>
 */
@RestController
@RequestMapping("/api/students")
public class StudentController {

    private final StudentService studentService;
    private final StudentStateService studentStateService;
    private final StudentDeleteService studentDeleteService;

    public StudentController(StudentService studentService, StudentStateService studentStateService,
                             StudentDeleteService studentDeleteService) {
        this.studentService = studentService;
        this.studentStateService = studentStateService;
        this.studentDeleteService = studentDeleteService;
    }

    /** §5.1 学生列表：keyword 姓名模糊、gradeCode 年级字典项、status 学生状态、page/size 分页。 */
    @PostMapping
    public ApiResponse<PageResult<StudentListItemVO>> page(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "gradeCode", required = false) String gradeCode,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        StudentQuery query = new StudentQuery(keyword, gradeCode, status, page, size);
        return ApiResponse.ok(studentService.page(teacher.id(), query));
    }

    /** §5.2 新增学生（含分学科收费标准），返回 StudentDetailVO。 */
    @PostMapping("/create")
    public ApiResponse<StudentDetailVO> create(@CurrentTeacher LoginTeacher teacher,
                                               @Valid @RequestBody StudentCreateRequest req) {
        return ApiResponse.ok(studentService.create(teacher.id(), req));
    }

    /** 批量导入学生：逐行复用建档规则，返回成功/失败行数与失败明细。 */
    @PostMapping("/import")
    public ApiResponse<StudentImportResultVO> importStudents(@CurrentTeacher LoginTeacher teacher,
                                                            @Valid @RequestBody StudentImportRequest req) {
        return ApiResponse.ok(studentService.importStudents(teacher.id(), req));
    }

    /** 物理删除学生档案及其全部关联业务数据（不可逆）。 */
    @PostMapping("/{id}/delete")
    public ApiResponse<Void> delete(@CurrentTeacher LoginTeacher teacher,
                                    @PathVariable("id") Long id) {
        studentDeleteService.delete(teacher.id(), id);
        return ApiResponse.ok();
    }

    /** §5.3 编辑学生档案（不改状态/单价/课程），返回 StudentDetailVO。 */
    @PostMapping("/{id}/update")
    public ApiResponse<StudentDetailVO> update(@CurrentTeacher LoginTeacher teacher,
                                               @PathVariable("id") Long id,
                                               @Valid @RequestBody StudentUpdateRequest req) {
        return ApiResponse.ok(studentService.update(teacher.id(), id, req));
    }

    /** §5.4 学生详情：档案 + 收费标准 + 课程 + 活课次汇总。 */
    @PostMapping("/{id}")
    public ApiResponse<StudentDetailVO> detail(@CurrentTeacher LoginTeacher teacher,
                                               @PathVariable("id") Long id) {
        return ApiResponse.ok(studentService.detail(teacher.id(), id));
    }

    /** §5.5 改单价：仅更新该生该学科 student_price.unit_price，返回 StudentPriceVO。 */
    @PostMapping("/{id}/prices/{subjectId}")
    public ApiResponse<StudentPriceVO> updatePrice(@CurrentTeacher LoginTeacher teacher,
                                                   @PathVariable("id") Long id,
                                                   @PathVariable("subjectId") Long subjectId,
                                                   @Valid @RequestBody StudentPriceUpdateRequest req) {
        return ApiResponse.ok(studentService.updatePrice(teacher.id(), id, subjectId, req));
    }

    /** §5.6 结课：ACTIVE → CLOSED，名下 ACTIVE 课程同步结课，不触碰课次与账务。 */
    @PostMapping("/{id}/close")
    public ApiResponse<StudentStateResultVO> close(@CurrentTeacher LoginTeacher teacher,
                                                   SourceClient source,
                                                   @PathVariable("id") Long id,
                                                   @Valid @RequestBody(required = false) StudentStateRequest req) {
        return ApiResponse.ok(studentStateService.close(teacher.id(), source, id, req));
    }

    /** §5.6 暂停：ACTIVE → PAUSED，PENDING 课次标记暂停待排，不退款。 */
    @PostMapping("/{id}/pause")
    public ApiResponse<StudentStateResultVO> pause(@CurrentTeacher LoginTeacher teacher,
                                                   SourceClient source,
                                                   @PathVariable("id") Long id,
                                                   @Valid @RequestBody(required = false) StudentStateRequest req) {
        return ApiResponse.ok(studentStateService.pause(teacher.id(), source, id, req));
    }

    /** §5.6 恢复：PAUSED → ACTIVE，暂停待排课次转顺延待排并保留原收费单归属。 */
    @PostMapping("/{id}/resume")
    public ApiResponse<StudentStateResultVO> resume(@CurrentTeacher LoginTeacher teacher,
                                                    SourceClient source,
                                                    @PathVariable("id") Long id,
                                                    @Valid @RequestBody(required = false) StudentStateRequest req) {
        return ApiResponse.ok(studentStateService.resume(teacher.id(), source, id, req));
    }

    /** §5.6 退课：ACTIVE/PAUSED → WITHDRAWN，执行整退结算并返回 settlement。 */
    @PostMapping("/{id}/withdraw")
    public ApiResponse<StudentStateResultVO> withdraw(@CurrentTeacher LoginTeacher teacher,
                                                      SourceClient source,
                                                      @PathVariable("id") Long id,
                                                      @Valid @RequestBody(required = false) StudentStateRequest req) {
        return ApiResponse.ok(studentService.withdraw(teacher.id(), source, id, req));
    }

    /** §5.6 复课：WITHDRAWN → ACTIVE，按请求 prices 更新单价并新建课程轮次。 */
    @PostMapping("/{id}/reopen")
    public ApiResponse<StudentStateResultVO> reopen(@CurrentTeacher LoginTeacher teacher,
                                                    SourceClient source,
                                                    @PathVariable("id") Long id,
                                                    @Valid @RequestBody StudentReopenRequest req) {
        return ApiResponse.ok(studentStateService.reopen(teacher.id(), source, id, req));
    }
}
