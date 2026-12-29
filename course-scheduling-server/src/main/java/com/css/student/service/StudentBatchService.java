package com.css.student.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.common.enums.SourceClient;
import com.css.common.enums.StudentStatus;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.student.dto.StudentBatchGradeRequest;
import com.css.student.dto.StudentBatchStatusRequest;
import com.css.student.dto.StudentStateRequest;
import com.css.student.entity.Student;
import com.css.student.mapper.StudentMapper;
import com.css.student.vo.StudentBatchResultVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 学生批量操作：批量调整年级与批量暂停/恢复/结课。
 * 整批在同一事务内执行，任一学生校验或状态流转失败则全部回滚，避免半成功。
 */
@Service
public class StudentBatchService {

    private final StudentService studentService;
    private final StudentStateService studentStateService;
    private final StudentMapper studentMapper;
    private final DictService dictService;
    private final TeacherWriteLock teacherWriteLock;

    public StudentBatchService(StudentService studentService,
                               StudentStateService studentStateService,
                               StudentMapper studentMapper,
                               DictService dictService,
                               TeacherWriteLock teacherWriteLock) {
        this.studentService = studentService;
        this.studentStateService = studentStateService;
        this.studentMapper = studentMapper;
        this.dictService = dictService;
        this.teacherWriteLock = teacherWriteLock;
    }

    @Transactional(rollbackFor = Exception.class)
    public StudentBatchResultVO updateGrade(Long teacherId, StudentBatchGradeRequest req) {
        List<Long> ids = normalizeIds(req.studentIds());
        String targetGrade = dictService.requireEnabled(DictType.GRADE, req.targetGradeCode(),
                "targetGradeCode", "请选择有效的年级");
        teacherWriteLock.lock(teacherId);
        for (Long studentId : ids) {
            Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
            String status = student.getStatus();
            if (!StudentStatus.ACTIVE.getCode().equals(status)
                    && !StudentStatus.PAUSED.getCode().equals(status)) {
                throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED,
                        "学生当前状态不允许调整年级");
            }
        }
        for (Long studentId : ids) {
            studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                    .eq(Student::getId, studentId)
                    .set(Student::getGradeCode, targetGrade));
        }
        return new StudentBatchResultVO(ids.size(), ids);
    }

    @Transactional(rollbackFor = Exception.class)
    public StudentBatchResultVO updateStatus(Long teacherId, SourceClient source,
                                             StudentBatchStatusRequest req) {
        List<Long> ids = normalizeIds(req.studentIds());
        String action = req.action() == null ? "" : req.action().trim();
        if (!"pause".equals(action) && !"resume".equals(action) && !"close".equals(action)) {
            throw BizException.param("action", "不支持的批量状态操作");
        }
        StudentStateRequest stateRequest = req.toStateRequest();
        teacherWriteLock.lock(teacherId);
        for (Long studentId : ids) {
            switch (action) {
                case "pause" -> studentStateService.pause(teacherId, source, studentId, stateRequest);
                case "resume" -> studentStateService.resume(teacherId, source, studentId, stateRequest);
                case "close" -> studentStateService.close(teacherId, source, studentId, stateRequest);
                default -> throw BizException.param("action", "不支持的批量状态操作");
            }
        }
        return new StudentBatchResultVO(ids.size(), ids);
    }

    private static List<Long> normalizeIds(List<Long> studentIds) {
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : studentIds) {
            if (id == null) {
                throw BizException.param("studentIds", "学生不能为空");
            }
            unique.add(id);
        }
        return new ArrayList<>(unique);
    }
}
