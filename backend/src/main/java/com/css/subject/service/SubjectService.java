package com.css.subject.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.mapper.SubjectStatRow;
import com.css.subject.vo.SubjectVO;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学科只读服务（tasks 3.1）：无任何写方法。
 */
@Service
public class SubjectService {

    private final SubjectMapper subjectMapper;

    public SubjectService(SubjectMapper subjectMapper) {
        this.subjectMapper = subjectMapper;
    }

    /**
     * 学科列表：按 sort_order ASC, id ASC；enabledOnly=true 时仅返回启用学科。
     * studentCount / priceMin / priceMax 只统计当前教师名下、修读该学科且学生状态为在读(ACTIVE)/暂停(PAUSED)的数据。
     */
    public List<SubjectVO> list(Long teacherId, boolean enabledOnly) {
        LambdaQueryWrapper<Subject> wrapper = new LambdaQueryWrapper<>();
        if (enabledOnly) {
            wrapper.eq(Subject::getEnabled, true);
        }
        wrapper.orderByAsc(Subject::getSortOrder).orderByAsc(Subject::getId);
        List<Subject> subjects = subjectMapper.selectList(wrapper);
        if (subjects.isEmpty()) {
            return List.of();
        }
        Map<Long, SubjectStatRow> statsBySubject = subjectMapper.selectStatsByTeacher(teacherId).stream()
                .collect(Collectors.toMap(SubjectStatRow::getSubjectId, Function.identity(), (a, b) -> a));
        return subjects.stream()
                .map(subject -> toVO(subject, statsBySubject.get(subject.getId())))
                .toList();
    }

    /** 学科存在性校验：不存在抛 40401（供后续波次学生/课程等使用）。 */
    public Subject getExistingOrThrow(Long subjectId) {
        Subject subject = subjectId == null ? null : subjectMapper.selectById(subjectId);
        if (subject == null) {
            throw BizException.notFound("学科");
        }
        return subject;
    }

    /** 学科启用校验：不存在抛 40401；已停用抛 42201（供后续波次建档/复课等使用）。 */
    public Subject getEnabledOrThrow(Long subjectId) {
        Subject subject = getExistingOrThrow(subjectId);
        if (!Boolean.TRUE.equals(subject.getEnabled())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学科已停用");
        }
        return subject;
    }

    private SubjectVO toVO(Subject subject, SubjectStatRow stat) {
        int studentCount = stat == null || stat.getStudentCount() == null ? 0 : Math.toIntExact(stat.getStudentCount());
        Integer priceMin = stat == null ? null : stat.getPriceMin();
        Integer priceMax = stat == null ? null : stat.getPriceMax();
        return new SubjectVO(
                subject.getId(),
                subject.getName(),
                Boolean.TRUE.equals(subject.getEnabled()),
                subject.getSortOrder() == null ? 0 : subject.getSortOrder(),
                studentCount,
                priceMin,
                priceMax);
    }
}
