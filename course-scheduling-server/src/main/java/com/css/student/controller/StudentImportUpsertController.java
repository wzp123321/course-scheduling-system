package com.css.student.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.student.dto.StudentImportRequest;
import com.css.student.service.StudentImportUpsertService;
import com.css.student.vo.StudentImportUpsertResultVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学生批量导入（更新 + 查重）入口；原 /api/students/import 行为保持不变。 */
@RestController
@RequestMapping("/api/students")
public class StudentImportUpsertController {

    private final StudentImportUpsertService importUpsertService;

    public StudentImportUpsertController(StudentImportUpsertService importUpsertService) {
        this.importUpsertService = importUpsertService;
    }

    @PostMapping("/import-upsert")
    public ApiResponse<StudentImportUpsertResultVO> importRows(@CurrentTeacher LoginTeacher teacher,
                                                               @Valid @RequestBody StudentImportRequest req) {
        return ApiResponse.ok(importUpsertService.importRows(teacher.id(), req));
    }
}
