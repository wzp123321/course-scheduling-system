package com.css.student.service;

import com.css.common.web.BizException;
import com.css.common.web.PageResult;
import com.css.student.dto.StudentFilterQuery;
import com.css.student.dto.StudentQuery;
import com.css.student.vo.StudentListItemVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 学生列表学科筛选：复用既有学生查询（归属、关键字、年级、状态与价格装配），
 * 在服务端按当前学科收费标准过滤后再分页，保证总数与分页准确。
 */
@Service
public class StudentFilterService {

    private final StudentService studentService;

    public StudentFilterService(StudentService studentService) {
        this.studentService = studentService;
    }

    public PageResult<StudentListItemVO> page(Long teacherId, StudentFilterQuery q) {
        String rawKeyword = q == null ? null : q.keyword();
        if (rawKeyword != null && rawKeyword.trim().length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        int page = q.pageNumber();
        int size = q.pageSize();
        String keyword = q.keyword() == null ? null : q.keyword().trim();
        StudentQuery base = StudentQuery.of(keyword, q.gradeCode(), q.status(), page, size);
        if (q.subjectId() == null) {
            return studentService.page(teacherId, base);
        }
        List<StudentListItemVO> matched = new ArrayList<>();
        long total = 0;
        for (int p = 1; p <= 100; p++) {
            PageResult<StudentListItemVO> result = studentService.page(teacherId,
                    StudentQuery.of(keyword, q.gradeCode(), q.status(), p, 100));
            if (p == 1) {
                total = result.total();
            }
            if (result.list().isEmpty()) {
                break;
            }
            for (StudentListItemVO item : result.list()) {
                boolean hasSubject = item.prices() != null && item.prices().stream()
                        .anyMatch(price -> q.subjectId().equals(price.subjectId()));
                if (hasSubject) {
                    matched.add(item);
                }
            }
            if ((long) p * 100 >= total) {
                break;
            }
        }
        long matchedTotal = matched.size();
        int from = Math.min((page - 1) * size, matched.size());
        int to = Math.min(from + size, matched.size());
        return PageResult.of(new ArrayList<>(matched.subList(from, to)), matchedTotal, page, size);
    }
}
