package com.css.student.service;

import com.css.common.enums.StudentStatus;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.student.entity.Student;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在原物理删除服务外增加教学/账务事实保护：仅允许删除尚无课次、收费单、退费单或未挂账退款的误建档案。
 * 原服务保留级联清理能力，已有事实的学生必须走退课或结课，避免误删历史凭证。
 */
@Service
@Primary
public class ProtectedStudentDeleteService extends StudentDeleteService {

    private final StudentService studentService;
    private final JdbcTemplate jdbcTemplate;

    public ProtectedStudentDeleteService(StudentService studentService, JdbcTemplate jdbcTemplate) {
        super(studentService, jdbcTemplate);
        this.studentService = studentService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long teacherId, Long studentId) {
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        if (!StudentStatus.ACTIVE.getCode().equals(student.getStatus()) || hasProtectedBusinessData(studentId)) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED,
                    "仅可删除在读且尚无课次、收费单、退费单或未挂账退款记录的误建档案；已有业务记录或已结课、退课的学生不可删除，请保留档案");
        }
        super.delete(teacherId, studentId);
    }

    /** 已产生教学或账务事实的学生不再物理删除，避免误删历史课次与收费/退费凭证。 */
    private boolean hasProtectedBusinessData(Long studentId) {
        String sql = "SELECT "
                + "(SELECT COUNT(*) FROM css_lesson WHERE student_id = ?) + "
                + "(SELECT COUNT(*) FROM css_bill WHERE student_id = ?) + "
                + "(SELECT COUNT(*) FROM css_refund WHERE student_id = ?) + "
                + "(SELECT COUNT(*) FROM css_refund_pending WHERE student_id = ?)";
        Long count = jdbcTemplate.queryForObject(sql, Long.class,
                studentId, studentId, studentId, studentId);
        return count != null && count > 0;
    }
}
