package com.css.student.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.student.dto.StudentSubjectAddRequest;
import com.css.student.service.StudentSubjectService;
import com.css.student.vo.StudentDetailVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 既有学生新增学科入口：新增收费标准与一轮课程，不生成课次。 */
@RestController
@RequestMapping("/api/students")
public class StudentSubjectController {

    private final StudentSubjectService studentSubjectService;

    public StudentSubjectController(StudentSubjectService studentSubjectService) {
        this.studentSubjectService = studentSubjectService;
    }

    @PostMapping("/{id}/subjects")
    public ApiResponse<StudentDetailVO> addSubject(@CurrentTeacher LoginTeacher teacher,
                                                   @PathVariable("id") Long id,
                                                   @Valid @RequestBody StudentSubjectAddRequest req) {
        return ApiResponse.ok(studentSubjectService.addSubject(teacher.id(), id, req));
    }
}
