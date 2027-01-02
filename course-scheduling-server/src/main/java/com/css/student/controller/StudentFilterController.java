package com.css.student.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import com.css.student.dto.StudentFilterQuery;
import com.css.student.service.StudentFilterService;
import com.css.student.vo.StudentListItemVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学生列表增强筛选入口：支持按学科过滤，不改变原 /api/students 查询行为。 */
@RestController
@RequestMapping("/api/students")
public class StudentFilterController {

    private final StudentFilterService studentFilterService;

    public StudentFilterController(StudentFilterService studentFilterService) {
        this.studentFilterService = studentFilterService;
    }

    @PostMapping("/filter")
    public ApiResponse<PageResult<StudentListItemVO>> page(@CurrentTeacher LoginTeacher teacher,
                                                           @Valid @RequestBody(required = false) StudentFilterQuery query) {
        StudentFilterQuery q = query == null
                ? new StudentFilterQuery(null, null, null, null, 1, 20)
                : query;
        return ApiResponse.ok(studentFilterService.page(teacher.id(), q));
    }
}
