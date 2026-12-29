package com.css.student.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.student.dto.StudentBatchGradeRequest;
import com.css.student.dto.StudentBatchStatusRequest;
import com.css.student.service.StudentBatchService;
import com.css.student.vo.StudentBatchResultVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学生批量操作入口：批量调整年级、批量暂停/恢复/结课。 */
@RestController
@RequestMapping("/api/students/batch")
public class StudentBatchController {

    private final StudentBatchService studentBatchService;

    public StudentBatchController(StudentBatchService studentBatchService) {
        this.studentBatchService = studentBatchService;
    }

    @PostMapping("/grade")
    public ApiResponse<StudentBatchResultVO> updateGrade(@CurrentTeacher LoginTeacher teacher,
                                                         @Valid @RequestBody StudentBatchGradeRequest req) {
        return ApiResponse.ok(studentBatchService.updateGrade(teacher.id(), req));
    }

    @PostMapping("/status")
    public ApiResponse<StudentBatchResultVO> updateStatus(@CurrentTeacher LoginTeacher teacher,
                                                          SourceClient source,
                                                          @Valid @RequestBody StudentBatchStatusRequest req) {
        return ApiResponse.ok(studentBatchService.updateStatus(teacher.id(), source, req));
    }
}
