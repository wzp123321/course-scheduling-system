package com.css.billing.service;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * billing 包内共享的查询/组装支撑（单价、学科、学生、JSON 序列化、分页校验）。
 * 不写库、不写操作记录，仅被 billing.service 注入复用。
 */
@Component
public class BillingSupport {

    private final StudentPriceMapper studentPriceMapper;
    private final CourseMapper courseMapper;
    private final StudentMapper studentMapper;
    private final SubjectMapper subjectMapper;
    private final ObjectMapper objectMapper;

    public BillingSupport(StudentPriceMapper studentPriceMapper, CourseMapper courseMapper,
                          StudentMapper studentMapper, SubjectMapper subjectMapper, ObjectMapper objectMapper) {
        this.studentPriceMapper = studentPriceMapper;
        this.courseMapper = courseMapper;
        this.studentMapper = studentMapper;
        this.subjectMapper = subjectMapper;
        this.objectMapper = objectMapper;
    }

    /** 生成时当前学科单价（分）；缺失抛 42210。 */
    public int currentPrice(Long studentId, Long subjectId) {
        StudentPrice price = studentPriceMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId)
                .eq(StudentPrice::getSubjectId, subjectId));
        if (price == null || price.getUnitPrice() == null) {
            throw BizException.of(ErrorCode.PRICE_MISSING, "学生缺少学科收费标准，无法生成收费单");
        }
        return price.getUnitPrice();
    }

    /** 课程 → 学科 ID；课程不存在返回 null。 */
    public Long subjectIdOfCourse(Long courseId) {
        if (courseId == null) {
            return null;
        }
        Course course = courseMapper.selectById(courseId);
        return course == null ? null : course.getSubjectId();
    }

    /** 学科名称；不存在返回 null。 */
    public String subjectName(Long subjectId) {
        if (subjectId == null) {
            return null;
        }
        Subject subject = subjectMapper.selectById(subjectId);
        return subject == null ? null : subject.getName();
    }

    /** 学生姓名；不存在返回 null。 */
    public String studentName(Long studentId) {
        if (studentId == null) {
            return null;
        }
        Student student = studentMapper.selectById(studentId);
        return student == null ? null : student.getName();
    }

    /** 组装 operation_log.extra 的 JSON 字符串；序列化失败返回 null（不阻断业务）。 */
    public String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    /** 分页参数校验（page ≥ 1、1 ≤ size ≤ 100），非法抛 40001。 */
    public void checkPage(int page, int size) {
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
    }

    /** 便于调用方构造 extra 的有序 Map。 */
    public static Map<String, Object> extra(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}
