package com.css.student.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentPriceUpdateRequest;
import com.css.student.dto.StudentQuery;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生档案接口（api-contract.md §5.1–§5.5）：
 * 列表、新增（含分学科收费标准）、编辑档案、详情、改单价。教师身份只取自令牌（@CurrentTeacher）。
 * <p>写请求的 X-Source-Client 由 SourceClientFilter 统一校验（缺失/非法 → 40003）；
 * 本组接口按契约不写操作记录。学生状态操作接口由后续泳道在本控制器补充。</p>
 * <p>GET /api/students/{id}/operation-logs 由 common.log 的 OperationLogController 提供，此处不重复映射。</p>
 */
@RestController
@RequestMapping("/api/students")
public class StudentController {

    private final StudentService studentService;

    public StudentController(StudentService studentService) {
        this.studentService = studentService;
    }

    /** §5.1 学生列表：keyword 姓名模糊、grade 年级、status 学生状态、page/size 分页。 */
    @GetMapping
    public ApiResponse<PageResult<StudentListItemVO>> page(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "grade", required = false) String grade,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", required = false, defaultValue = "1") int page,
            @RequestParam(value = "size", required = false, defaultValue = "20") int size) {
        StudentQuery query = new StudentQuery(keyword, grade, status, page, size);
        return ApiResponse.ok(studentService.page(teacher.id(), query));
    }

    /** §5.2 新增学生（含分学科收费标准），返回 StudentDetailVO。 */
    @PostMapping
    public ApiResponse<StudentDetailVO> create(@CurrentTeacher LoginTeacher teacher,
                                               @Valid @RequestBody StudentCreateRequest req) {
        return ApiResponse.ok(studentService.create(teacher.id(), req));
    }

    /** §5.3 编辑学生档案（不改状态/单价/课程），返回 StudentDetailVO。 */
    @PutMapping("/{id}")
    public ApiResponse<StudentDetailVO> update(@CurrentTeacher LoginTeacher teacher,
                                               @PathVariable("id") Long id,
                                               @Valid @RequestBody StudentUpdateRequest req) {
        return ApiResponse.ok(studentService.update(teacher.id(), id, req));
    }

    /** §5.4 学生详情：档案 + 收费标准 + 课程 + 活课次汇总。 */
    @GetMapping("/{id}")
    public ApiResponse<StudentDetailVO> detail(@CurrentTeacher LoginTeacher teacher,
                                               @PathVariable("id") Long id) {
        return ApiResponse.ok(studentService.detail(teacher.id(), id));
    }

    /** §5.5 改单价：仅更新该生该学科 student_price.unit_price，返回 StudentPriceVO。 */
    @PutMapping("/{id}/prices/{subjectId}")
    public ApiResponse<StudentPriceVO> updatePrice(@CurrentTeacher LoginTeacher teacher,
                                                   @PathVariable("id") Long id,
                                                   @PathVariable("subjectId") Long subjectId,
                                                   @Valid @RequestBody StudentPriceUpdateRequest req) {
        return ApiResponse.ok(studentService.updatePrice(teacher.id(), id, subjectId, req));
    }
}
