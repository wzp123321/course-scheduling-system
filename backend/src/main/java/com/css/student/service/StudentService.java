package com.css.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.common.enums.CourseStatus;
import com.css.common.enums.Gender;
import com.css.common.enums.StudentStatus;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentPriceUpdateRequest;
import com.css.student.dto.StudentQuery;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.student.mapper.StudentQueryMapper;
import com.css.student.mapper.StudentSummaryRow;
import com.css.student.vo.CourseVO;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import com.css.student.vo.StudentSummaryVO;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.service.SubjectService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 学生档案服务（tasks 3.2 / api-contract.md §5.1–§5.5）：
 * 列表（当前教师隔离、姓名模糊/年级/状态筛选、分页 id DESC）、建档（事务内建学生 + 分学科收费标准 +
 * 每学科一条 round=1 ACTIVE 课程）、编辑档案（只改档案列）、详情（档案 + 收费 + 课程 + 活课次汇总）、改单价。
 * <p>契约口径：建档/编辑/改单价均<b>不写操作记录</b>（非状态变更，§5.2 明确「不写操作记录」）；
 * 学生状态机（结课/暂停/恢复/退课/复课）由 {@code StudentStateService} / 后续泳道实现。</p>
 * <p>数据隔离：student 无 teacher_id，归属一律经 {@code course.teacher_id} 反查；不存在/非本人统一 40401。</p>
 */
@Service
public class StudentService {

    /** 家长电话：非空时须为 1 开头的 11 位手机号。 */
    private static final Pattern PARENT_PHONE = Pattern.compile("^1\\d{10}$");

    private static final int NAME_MAX = 20;
    private static final int GRADE_MAX = 10;
    private static final int ADDRESS_MAX = 60;
    private static final int PARENT_NAME_MAX = 20;
    private static final int SCHOOL_MAX = 30;
    private static final int REMARK_MAX = 100;

    private static final int PAGE_SIZE_MIN = 1;
    private static final int PAGE_SIZE_MAX = 100;

    private final StudentMapper studentMapper;
    private final StudentPriceMapper studentPriceMapper;
    private final CourseMapper courseMapper;
    private final StudentQueryMapper studentQueryMapper;
    private final SubjectMapper subjectMapper;
    private final SubjectService subjectService;

    public StudentService(StudentMapper studentMapper,
                          StudentPriceMapper studentPriceMapper,
                          CourseMapper courseMapper,
                          StudentQueryMapper studentQueryMapper,
                          SubjectMapper subjectMapper,
                          SubjectService subjectService) {
        this.studentMapper = studentMapper;
        this.studentPriceMapper = studentPriceMapper;
        this.courseMapper = courseMapper;
        this.studentQueryMapper = studentQueryMapper;
        this.subjectMapper = subjectMapper;
        this.subjectService = subjectService;
    }

    // ------------------------------------------------------------------ 列表

    /**
     * 学生列表分页（§5.1）：仅当前教师名下（经 course.teacher_id 反查，去重），id DESC；
     * keyword 姓名模糊、grade 精确、status 为 studentStatus code；响应 {list,total,page,size}。
     */
    public PageResult<StudentListItemVO> page(Long teacherId, StudentQuery q) {
        int page = q == null ? 1 : q.page();
        int size = q == null ? 20 : q.size();
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < PAGE_SIZE_MIN || size > PAGE_SIZE_MAX) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
        String keyword = escapeLike(trimToNull(q == null ? null : q.keyword()));
        String grade = trimToNull(q == null ? null : q.grade());
        String status = parseStatusFilter(q == null ? null : q.status());

        long total = studentQueryMapper.countByTeacher(teacherId, keyword, grade, status);
        if (total <= 0L) {
            return PageResult.of(List.of(), 0L, page, size);
        }
        long offset = (long) (page - 1) * size;
        if (offset >= total) {
            return PageResult.of(List.of(), total, page, size);
        }
        List<Student> students = studentQueryMapper.selectPageByTeacher(teacherId, keyword, grade, status, offset, size);
        if (students == null || students.isEmpty()) {
            return PageResult.of(List.of(), total, page, size);
        }
        List<Long> studentIds = students.stream().map(Student::getId).toList();
        Map<Long, List<StudentPriceVO>> pricesByStudent = loadPrices(studentIds);
        List<StudentListItemVO> list = new ArrayList<>(students.size());
        for (Student s : students) {
            list.add(new StudentListItemVO(
                    s.getId(), s.getName(), s.getGender(), Gender.labelOf(s.getGender()), s.getGrade(),
                    s.getStatus(), StudentStatus.labelOf(s.getStatus()),
                    s.getParentName(), s.getParentPhone(), s.getSchool(), s.getAddress(), s.getRemark(),
                    pricesByStudent.getOrDefault(s.getId(), List.of()),
                    s.getCreatedAt(), s.getUpdatedAt()));
        }
        return PageResult.of(list, total, page, size);
    }

    // ------------------------------------------------------------------ 建档

    /**
     * 新增学生（§5.2，单事务）：建学生（status=ACTIVE）→ 每学科写 student_price 并建 course（round=1, ACTIVE）。
     * 错误：40001 字段校验/prices 为空；40902 同一学生同一学科收费重复（含请求内重复 subjectId）；
     * 40401 学科不存在；42201 学科已停用。不写操作记录（建档非状态变更）。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentDetailVO create(Long teacherId, StudentCreateRequest req) {
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        validateProfile(req.name(), req.gender(), req.grade(), req.address(),
                req.parentName(), req.parentPhone(), req.school(), req.remark());

        List<PriceItemRequest> prices = req.prices();
        if (prices == null || prices.isEmpty()) {
            throw BizException.param("prices", "收费标准不能为空");
        }
        // 逐项校验 + 请求内重复 subjectId → 40902（api-contract.md §5.2：含请求内重复）
        Set<Long> subjectIds = new LinkedHashSet<>();
        for (int i = 0; i < prices.size(); i++) {
            PriceItemRequest item = prices.get(i);
            validatePriceItem(item, i);
            if (!subjectIds.add(item.subjectId())) {
                throw BizException.of(ErrorCode.PRICE_DUPLICATE);
            }
        }
        // 学科存在且启用：不存在 40401、已停用 42201（在写入前校验，失败不留任何数据）
        for (Long subjectId : subjectIds) {
            subjectService.getEnabledOrThrow(subjectId);
        }

        Student student = new Student();
        student.setName(req.name());
        student.setGender(normalizeGender(req.gender()));
        student.setGrade(req.grade());
        student.setAddress(nvl(req.address()));
        student.setParentName(nvl(req.parentName()));
        student.setParentPhone(nvl(req.parentPhone()));
        student.setSchool(nvl(req.school()));
        student.setRemark(nvl(req.remark()));
        student.setStatus(StudentStatus.ACTIVE.getCode());
        studentMapper.insert(student);

        try {
            for (PriceItemRequest item : prices) {
                StudentPrice price = new StudentPrice();
                price.setStudentId(student.getId());
                price.setSubjectId(item.subjectId());
                price.setUnitPrice(item.unitPrice());
                studentPriceMapper.insert(price);

                Course course = new Course();
                course.setTeacherId(teacherId);
                course.setStudentId(student.getId());
                course.setSubjectId(item.subjectId());
                course.setStatus(CourseStatus.ACTIVE.getCode());
                course.setRound(1);
                courseMapper.insert(course);
            }
        } catch (DuplicateKeyException ex) {
            // uk_student_price 唯一键兜底（并发/异常路径）→ 40902
            throw BizException.of(ErrorCode.PRICE_DUPLICATE);
        }
        return detail(teacherId, student.getId());
    }

    // ------------------------------------------------------------------ 编辑档案

    /**
     * 编辑学生档案（§5.3）：可编辑任意状态学生；仅更新档案列，不改变 status / 单价 / 课程。
     * 归属校验失败（不存在或非本人）→ 40401。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentDetailVO update(Long teacherId, Long studentId, StudentUpdateRequest req) {
        Student existing = assertOwned(teacherId, studentId);
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        validateProfile(req.name(), req.gender(), req.grade(), req.address(),
                req.parentName(), req.parentPhone(), req.school(), req.remark());

        // 只 SET 档案列：不触碰 status / student_price / course
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, existing.getId())
                .set(Student::getName, req.name())
                .set(Student::getGender, normalizeGender(req.gender()))
                .set(Student::getGrade, req.grade())
                .set(Student::getAddress, nvl(req.address()))
                .set(Student::getParentName, nvl(req.parentName()))
                .set(Student::getParentPhone, nvl(req.parentPhone()))
                .set(Student::getSchool, nvl(req.school()))
                .set(Student::getRemark, nvl(req.remark())));
        return detail(teacherId, existing.getId());
    }

    // ------------------------------------------------------------------ 详情

    /**
     * 学生详情（§5.4）：档案 + 分学科收费标准 + 当前教师名下课程 + 活课次汇总；
     * 不内嵌操作记录（学生维度操作记录由 common.log 的 GET /api/students/{id}/operation-logs 分页查询）。
     * 不存在/非本人 → 40401。
     */
    public StudentDetailVO detail(Long teacherId, Long studentId) {
        Student student = assertOwned(teacherId, studentId);
        Long id = student.getId();
        List<StudentPriceVO> prices = loadPrices(List.of(id)).getOrDefault(id, List.of());
        List<CourseVO> courses = loadCourses(teacherId, id);
        StudentSummaryVO summary = loadSummary(teacherId, id);
        return new StudentDetailVO(
                id, student.getName(), student.getGender(), Gender.labelOf(student.getGender()), student.getGrade(),
                student.getStatus(), StudentStatus.labelOf(student.getStatus()),
                student.getParentName(), student.getParentPhone(), student.getSchool(),
                student.getAddress(), student.getRemark(),
                prices, courses, summary,
                student.getCreatedAt(), student.getUpdatedAt());
    }

    // ------------------------------------------------------------------ 改单价

    /**
     * 改单价（§5.5）：归属校验（40401）→ 该生该学科 student_price 必须存在（否则 40401）→ 更新 unit_price；
     * 不修改已生成收费单上的单价快照（bill_item），不影响已计费课次；不写操作记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentPriceVO updatePrice(Long teacherId, Long studentId, Long subjectId, StudentPriceUpdateRequest req) {
        assertOwned(teacherId, studentId);
        Integer unitPrice = req == null ? null : req.unitPrice();
        validateUnitPrice(unitPrice, "unitPrice");

        StudentPrice price = subjectId == null ? null : studentPriceMapper.selectOne(
                new LambdaQueryWrapper<StudentPrice>()
                        .eq(StudentPrice::getStudentId, studentId)
                        .eq(StudentPrice::getSubjectId, subjectId));
        if (price == null) {
            throw BizException.notFound("收费标准");
        }
        studentPriceMapper.update(null, new LambdaUpdateWrapper<StudentPrice>()
                .eq(StudentPrice::getId, price.getId())
                .eq(StudentPrice::getStudentId, studentId)
                .eq(StudentPrice::getSubjectId, subjectId)
                .set(StudentPrice::getUnitPrice, unitPrice));

        Subject subject = subjectMapper.selectById(subjectId);
        return new StudentPriceVO(subjectId, subject == null ? "" : subject.getName(), unitPrice);
    }

    // ------------------------------------------------------------------ 归属校验

    /**
     * 学生归属校验：学生存在且属于当前教师（EXISTS course(teacher_id, student_id)）；否则统一 40401。
     *
     * @return 学生实体
     */
    public Student assertOwned(Long teacherId, Long studentId) {
        if (teacherId == null || studentId == null) {
            throw BizException.notFound("学生");
        }
        Long owned = courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)
                .eq(Course::getStudentId, studentId));
        if (owned == null || owned <= 0L) {
            throw BizException.notFound("学生");
        }
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw BizException.notFound("学生");
        }
        return student;
    }

    // ------------------------------------------------------------------ 查询组装

    /**
     * 批量加载学生收费标准：按学科 sort_order ASC, subject_id ASC, student_price.id ASC 排序；
     * 返回 studentId → List&lt;StudentPriceVO&gt;。
     */
    private Map<Long, List<StudentPriceVO>> loadPrices(List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        List<StudentPrice> rows = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                .in(StudentPrice::getStudentId, studentIds));
        if (rows == null || rows.isEmpty()) {
            return Map.of();
        }
        Set<Long> subjectIds = rows.stream()
                .map(StudentPrice::getSubjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Subject> subjectById = loadSubjects(subjectIds);
        Comparator<StudentPrice> order = Comparator
                .comparingInt((StudentPrice p) -> subjectSortOrder(subjectById.get(p.getSubjectId())))
                .thenComparingLong(p -> p.getSubjectId() == null ? Long.MAX_VALUE : p.getSubjectId())
                .thenComparingLong(p -> p.getId() == null ? Long.MAX_VALUE : p.getId());
        List<StudentPrice> sorted = new ArrayList<>(rows);
        sorted.sort(order);

        Map<Long, List<StudentPriceVO>> result = new HashMap<>();
        for (StudentPrice row : sorted) {
            Subject subject = subjectById.get(row.getSubjectId());
            result.computeIfAbsent(row.getStudentId(), key -> new ArrayList<>())
                    .add(new StudentPriceVO(row.getSubjectId(),
                            subject == null ? "" : subject.getName(),
                            row.getUnitPrice()));
        }
        return result;
    }

    /**
     * 当前教师名下该学生的全部课程（含历史轮次）：按学科 sort_order ASC, subject_id ASC, course.id ASC 排序。
     */
    private List<CourseVO> loadCourses(Long teacherId, Long studentId) {
        List<Course> courses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)
                .eq(Course::getStudentId, studentId));
        if (courses == null || courses.isEmpty()) {
            return List.of();
        }
        Set<Long> subjectIds = courses.stream()
                .map(Course::getSubjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Subject> subjectById = loadSubjects(subjectIds);
        Comparator<Course> order = Comparator
                .comparingInt((Course c) -> subjectSortOrder(subjectById.get(c.getSubjectId())))
                .thenComparingLong(c -> c.getSubjectId() == null ? Long.MAX_VALUE : c.getSubjectId())
                .thenComparingLong(c -> c.getId() == null ? Long.MAX_VALUE : c.getId());
        List<Course> sorted = new ArrayList<>(courses);
        sorted.sort(order);

        List<CourseVO> result = new ArrayList<>(sorted.size());
        for (Course course : sorted) {
            Subject subject = subjectById.get(course.getSubjectId());
            result.add(new CourseVO(
                    course.getId(),
                    course.getSubjectId(),
                    subject == null ? "" : subject.getName(),
                    course.getStatus(),
                    CourseStatus.labelOf(course.getStatus()),
                    course.getRound(),
                    course.getCreatedAt()));
        }
        return result;
    }

    private StudentSummaryVO loadSummary(Long teacherId, Long studentId) {
        StudentSummaryRow row = studentQueryMapper.selectSummary(teacherId, studentId);
        if (row == null) {
            return new StudentSummaryVO(0, 0, 0, 0, 0, 0, 0);
        }
        return new StudentSummaryVO(
                intOf(row.getTaughtCount()),
                intOf(row.getCompletedCount()),
                intOf(row.getPartialCount()),
                intOf(row.getPendingCount()),
                intOf(row.getPausedPendingCount()),
                intOf(row.getDeferredPendingCount()),
                intOf(row.getLiveLessonCount()));
    }

    private Map<Long, Subject> loadSubjects(Collection<Long> subjectIds) {
        if (subjectIds == null || subjectIds.isEmpty()) {
            return Map.of();
        }
        List<Subject> subjects = subjectMapper.selectBatchIds(subjectIds);
        if (subjects == null || subjects.isEmpty()) {
            return Map.of();
        }
        return subjects.stream().collect(Collectors.toMap(Subject::getId, Function.identity(), (a, b) -> a));
    }

    private static int subjectSortOrder(Subject subject) {
        if (subject == null || subject.getSortOrder() == null) {
            return Integer.MAX_VALUE;
        }
        return subject.getSortOrder();
    }

    private static int intOf(Long value) {
        if (value == null) {
            return 0;
        }
        return (int) Math.min(value.longValue(), Integer.MAX_VALUE);
    }

    // ------------------------------------------------------------------ 校验与归一化

    /** 服务层兜底校验档案字段（Controller 已由 @Valid 触发，直接调用服务时同样生效）。 */
    private void validateProfile(String name, String gender, String grade, String address,
                                 String parentName, String parentPhone, String school, String remark) {
        if (name == null || name.isBlank()) {
            throw BizException.param("name", "学生姓名不能为空");
        }
        if (name.length() > NAME_MAX) {
            throw BizException.param("name", "学生姓名长度须为 1–20 个字符");
        }
        normalizeGender(gender);
        if (grade == null || grade.isBlank()) {
            throw BizException.param("grade", "年级不能为空");
        }
        if (grade.length() > GRADE_MAX) {
            throw BizException.param("grade", "年级长度须为 1–10 个字符");
        }
        checkMaxLength(address, ADDRESS_MAX, "address", "家庭住址不能超过 60 个字符");
        checkMaxLength(parentName, PARENT_NAME_MAX, "parentName", "家长联系人不能超过 20 个字符");
        if (parentPhone != null && !parentPhone.isEmpty() && !PARENT_PHONE.matcher(parentPhone).matches()) {
            throw BizException.param("parentPhone", "家长电话格式不正确，须为 1 开头的 11 位手机号");
        }
        checkMaxLength(school, SCHOOL_MAX, "school", "就读学校不能超过 30 个字符");
        checkMaxLength(remark, REMARK_MAX, "remark", "备注不能超过 100 个字符");
    }

    private static void checkMaxLength(String value, int max, String field, String message) {
        if (value != null && value.length() > max) {
            throw BizException.param(field, message);
        }
    }

    /** gender：null/空串 → 空串（未填）；否则须为 Gender code（MALE/FEMALE/UNKNOWN），非法 → 40001。 */
    private static String normalizeGender(String gender) {
        if (gender == null || gender.isEmpty()) {
            return "";
        }
        try {
            return Gender.of(gender).getCode();
        } catch (BizException ex) {
            throw BizException.param("gender", "性别取值非法");
        }
    }

    private static void validatePriceItem(PriceItemRequest item, int index) {
        if (item == null) {
            throw BizException.param("prices[" + index + "]", "收费标准项不能为空");
        }
        if (item.subjectId() == null) {
            throw BizException.param("prices[" + index + "].subjectId", "学科不能为空");
        }
        validateUnitPrice(item.unitPrice(), "prices[" + index + "].unitPrice");
    }

    private static void validateUnitPrice(Integer unitPrice, String field) {
        if (unitPrice == null) {
            throw BizException.param(field, "单价不能为空");
        }
        if (unitPrice < PriceItemRequest.UNIT_PRICE_MIN) {
            throw BizException.param(field, "单价必须大于等于 1 分");
        }
        if (unitPrice > PriceItemRequest.UNIT_PRICE_MAX) {
            throw BizException.param(field, "单价不能超过 9999900 分");
        }
    }

    /**
     * status 查询参数：空 → null；须为 studentStatus code，非法 → 40001（字段 status）。
     */
    private static String parseStatusFilter(String status) {
        String trimmed = trimToNull(status);
        if (trimmed == null) {
            return null;
        }
        try {
            return StudentStatus.of(trimmed).getCode();
        } catch (BizException ex) {
            throw BizException.param("status", "非法的学生状态: " + trimmed);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 转义 LIKE 通配符（\、%、_），使姓名搜索按字面子串匹配。 */
    private static String escapeLike(String keyword) {
        if (keyword == null) {
            return null;
        }
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}
