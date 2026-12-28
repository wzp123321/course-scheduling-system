package com.css.subject.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.subject.service.SubjectService;
import com.css.subject.vo.SubjectVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学科只读接口（api-contract.md §4.1）：仅暴露 GET，不提供任何写接口。
 */
@RestController
@RequestMapping("/api/subjects")
public class SubjectController {

    private final SubjectService subjectService;

    public SubjectController(SubjectService subjectService) {
        this.subjectService = subjectService;
    }

    @PostMapping
    public ApiResponse<List<SubjectVO>> list(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(value = "enabledOnly", required = false, defaultValue = "false") boolean enabledOnly) {
        return ApiResponse.ok(subjectService.list(teacher.id(), enabledOnly));
    }
}
