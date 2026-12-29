package com.css.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.StudentStatus;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.web.ErrorCode;
import com.css.common.web.BizException;
import com.css.student.dto.StudentSubjectAddRequest;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.student.vo.StudentDetailVO;
import com.css.subject.entity.Subject;
import com.css.subject.service.SubjectService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 既有学生新增学科：补充分学科收费标准并新建一轮在读课程，不生成课次、不改已有账单。
 * 仅在读/暂停学生可新增；同学科已有收费标准时拒绝（40902），避免覆盖原单价。
 */
@Service
public class StudentSubjectService {

    private final StudentService studentService;
    private final StudentPriceMapper studentPriceMapper;
    private final CourseMapper courseMapper;
    private final SubjectService subjectService;
    private final OperationLogger operationLogger;
    private final ObjectMapper objectMapper;

    public StudentSubjectService(StudentService studentService,
                                 StudentPriceMapper studentPriceMapper,
                                 CourseMapper courseMapper,
                                 SubjectService subjectService,
                                 OperationLogger operationLogger,
                                 ObjectMapper objectMapper) {
        this.studentService = studentService;
        this.studentPriceMapper = studentPriceMapper;
        this.courseMapper = courseMapper;
        this.subjectService = subjectService;
        this.operationLogger = operationLogger;
        this.objectMapper = objectMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public StudentDetailVO addSubject(Long teacherId, Long studentId, StudentSubjectAddRequest req) {
        if (req == null || req.subjectId() == null || req.unitPrice() == null) {
            throw BizException.param("subjectId", "请选择学科并填写单价");
        }
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        if (!StudentStatus.ACTIVE.getCode().equals(student.getStatus())
                && !StudentStatus.PAUSED.getCode().equals(student.getStatus())) {
            throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED, "仅在读或暂停学生可新增学科");
        }
        Subject subject = subjectService.getEnabledOrThrow(req.subjectId());

        long priceCount = studentPriceMapper.selectCount(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId)
                .eq(StudentPrice::getSubjectId, req.subjectId()));
        if (priceCount > 0) {
            throw BizException.of(ErrorCode.PRICE_DUPLICATE, "该学生已存在该学科收费标准");
        }
        long activeCourseCount = courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .eq(Course::getSubjectId, req.subjectId())
                .eq(Course::getStatus, "ACTIVE"));
        if (activeCourseCount > 0) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "该学生已存在该学科在读课程");
        }

        List<Course> history = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .eq(Course::getSubjectId, req.subjectId()));
        int maxRound = history.stream().map(Course::getRound).filter(r -> r != null)
                .max(Integer::compareTo).orElse(0);

        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(req.subjectId());
        price.setUnitPrice(req.unitPrice());
        studentPriceMapper.insert(price);

        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(req.subjectId());
        course.setStatus("ACTIVE");
        course.setRound(maxRound + 1);
        courseMapper.insert(course);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("newSubject", true);
        extra.put("subjectId", req.subjectId());
        extra.put("subjectName", subject.getName());
        extra.put("unitPrice", req.unitPrice());
        extra.put("courseId", course.getId());
        extra.put("round", course.getRound());
        operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.STUDENT, studentId,
                OperationAction.STUDENT_PRICE_UPDATE, null, null,
                "新增学科：" + subject.getName() + "，单价 " + req.unitPrice() + " 分/节",
                toJson(extra), List.of(), null));
        return studentService.detail(teacherId, studentId);
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
