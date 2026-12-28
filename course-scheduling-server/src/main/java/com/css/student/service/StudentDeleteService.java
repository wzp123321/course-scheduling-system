package com.css.student.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学生物理删除：校验归属后在同一事务内级联清理该生全部业务数据与档案。
 * 用于教师修正误建档案；操作不可逆，前端须二次确认。
 */
@Service
public class StudentDeleteService {

    private static final List<String> DELETE_SQL = List.of(
            "DELETE FROM css_attachment WHERE log_id IN (SELECT id FROM css_operation_log WHERE student_id = ?)",
            "DELETE FROM css_operation_log WHERE student_id = ?",
            "DELETE FROM css_lesson_note WHERE lesson_id IN (SELECT id FROM css_lesson WHERE student_id = ?)",
            "DELETE FROM css_bill_deduction WHERE student_id = ? OR lesson_id IN (SELECT id FROM css_lesson WHERE student_id = ?)",
            "DELETE FROM css_refund_item WHERE refund_id IN (SELECT id FROM css_refund WHERE student_id = ?)",
            "DELETE FROM css_refund WHERE student_id = ?",
            "DELETE FROM css_refund_pending WHERE student_id = ?",
            "DELETE FROM css_bill_item WHERE bill_id IN (SELECT id FROM css_bill WHERE student_id = ?)",
            "DELETE FROM css_bill WHERE student_id = ?",
            "DELETE FROM css_lesson WHERE student_id = ?",
            "DELETE FROM css_student_price WHERE student_id = ?",
            "DELETE FROM css_course WHERE student_id = ?",
            "DELETE FROM css_student WHERE id = ?"
    );

    private final StudentService studentService;
    private final JdbcTemplate jdbcTemplate;

    public StudentDeleteService(StudentService studentService, JdbcTemplate jdbcTemplate) {
        this.studentService = studentService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long teacherId, Long studentId) {
        studentService.lockOwnedForUpdate(teacherId, studentId);
        for (String sql : DELETE_SQL) {
            int placeholders = (int) sql.chars().filter(ch -> ch == '?').count();
            Object[] args = new Object[placeholders];
            java.util.Arrays.fill(args, studentId);
            jdbcTemplate.update(sql, args);
        }
    }
}
