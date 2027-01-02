package com.css.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.service.RefundPendingService;
import com.css.billing.service.RefundService;
import com.css.billing.vo.BillItemVO;
import com.css.common.enums.BillItemType;
import com.css.common.enums.BillStatus;
import com.css.common.enums.CourseStatus;
import com.css.common.enums.DeductionState;
import com.css.common.enums.Gender;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.enums.StudentStatus;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.common.region.RegionResolver;
import com.css.common.region.ResolvedAddress;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.lesson.service.LessonStateService;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentImportRequest;
import com.css.student.vo.StudentImportErrorVO;
import com.css.student.vo.StudentImportResultVO;
import com.css.student.dto.StudentPriceUpdateRequest;
import com.css.student.dto.StudentQuery;
import com.css.student.dto.StudentStateRequest;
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
import com.css.student.vo.OfflineCollectLessonVO;
import com.css.student.vo.RecalculatedBillVO;
import com.css.student.vo.RefundBriefVO;
import com.css.student.vo.StudentDetailVO;
import com.css.student.vo.StudentListItemVO;
import com.css.student.vo.StudentPriceVO;
import com.css.student.vo.StudentStateResultVO;
import com.css.student.vo.StudentSummaryVO;
import com.css.student.vo.WithdrawSettlementVO;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.service.SubjectService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * 学生状态机中的结课/暂停/恢复/复课由 {@code StudentStateService} 实现，退课及整退结算由本类
 * {@link #withdraw} 实现。</p>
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
    private final BillMapper billMapper;
    private final BillItemMapper billItemMapper;
    private final BillDeductionMapper billDeductionMapper;
    private final LessonMapper lessonMapper;
    private final RefundService refundService;
    private final RefundPendingService refundPendingService;
    private final LessonStateService lessonStateService;
    private final OperationLogger operationLogger;
    private final ObjectMapper objectMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final DictService dictService;
    private final RegionResolver regionResolver;
    private final TransactionTemplate rowTransactionTemplate;

    public StudentService(StudentMapper studentMapper,
                          StudentPriceMapper studentPriceMapper,
                          CourseMapper courseMapper,
                          StudentQueryMapper studentQueryMapper,
                          SubjectMapper subjectMapper,
                          SubjectService subjectService,
                          BillMapper billMapper,
                          BillItemMapper billItemMapper,
                          BillDeductionMapper billDeductionMapper,
                          LessonMapper lessonMapper,
                          RefundService refundService,
                          RefundPendingService refundPendingService,
                          LessonStateService lessonStateService,
                          OperationLogger operationLogger,
                          ObjectMapper objectMapper,
                          TeacherWriteLock teacherWriteLock,
                          DictService dictService,
                          RegionResolver regionResolver,
                          PlatformTransactionManager transactionManager) {
        this.studentMapper = studentMapper;
        this.studentPriceMapper = studentPriceMapper;
        this.courseMapper = courseMapper;
        this.studentQueryMapper = studentQueryMapper;
        this.subjectMapper = subjectMapper;
        this.subjectService = subjectService;
        this.billMapper = billMapper;
        this.billItemMapper = billItemMapper;
        this.billDeductionMapper = billDeductionMapper;
        this.lessonMapper = lessonMapper;
        this.refundService = refundService;
        this.refundPendingService = refundPendingService;
        this.lessonStateService = lessonStateService;
        this.operationLogger = operationLogger;
        this.objectMapper = objectMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.dictService = dictService;
        this.regionResolver = regionResolver;
        this.rowTransactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 列表

    /**
     * 学生列表分页（§5.1）：仅当前教师名下（经 course.teacher_id 反查，去重），id DESC；
     * keyword 姓名模糊、grade 精确、status 为 studentStatus code；响应 {list,total,page,size}。
     */
    public PageResult<StudentListItemVO> page(Long teacherId, StudentQuery q) {
        String rawKeyword = q == null ? null : q.keyword();
        if (rawKeyword != null && rawKeyword.trim().length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        int page = q == null ? 1 : q.page();
        int size = q == null ? 20 : q.size();
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < PAGE_SIZE_MIN || size > PAGE_SIZE_MAX) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
        String keyword = escapeLike(trimToNull(q == null ? null : q.keyword()));
        String gradeCode = trimToNull(q == null ? null : q.gradeCode());
        String status = parseStatusFilter(q == null ? null : q.status());

        long total = studentQueryMapper.countByTeacher(teacherId, keyword, gradeCode, status);
        if (total <= 0L) {
            return PageResult.of(List.of(), 0L, page, size);
        }
        long offset = (long) (page - 1) * size;
        if (offset >= total) {
            return PageResult.of(List.of(), total, page, size);
        }
        List<Student> students = studentQueryMapper.selectPageByTeacher(teacherId, keyword, gradeCode, status, offset, size);
        if (students == null || students.isEmpty()) {
            return PageResult.of(List.of(), total, page, size);
        }
        List<Long> studentIds = students.stream().map(Student::getId).toList();
        Map<Long, List<StudentPriceVO>> pricesByStudent = loadPrices(studentIds);
        Map<String, String> gradeLabels = dictService.gradeLabels();
        List<StudentListItemVO> list = new ArrayList<>(students.size());
        for (Student s : students) {
            list.add(new StudentListItemVO(
                    s.getId(), s.getName(), s.getGender(), Gender.labelOf(s.getGender()),
                    s.getGradeCode(), gradeLabels.getOrDefault(s.getGradeCode(), s.getGradeCode()),
                    s.getStatus(), StudentStatus.labelOf(s.getStatus()),
                    s.getParentName(), s.getParentPhone(), s.getSchool(), s.getAddress(),
                    s.getProvinceCode(), s.getProvinceName(), s.getCityCode(), s.getCityName(),
                    s.getDistrictCode(), s.getDistrictName(), s.getRemark(),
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
        teacherWriteLock.lock(teacherId);
        validateCreateRequest(req);
        List<PriceItemRequest> prices = req.prices();
        Set<Long> subjectIds = new LinkedHashSet<>();
        for (PriceItemRequest item : prices) {
            subjectIds.add(item.subjectId());
        }
        Student student = new Student();
        student.setName(req.name());
        student.setGender(normalizeGender(req.gender()));
        student.setGradeCode(req.gradeCode().trim());
        applyResolvedAddress(student, nvl(req.address()));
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

    /**
     * 批量导入：逐行复用 {@link #create} 的校验、课程自动生成与教师隔离规则；
     * 每行独立事务，失败行记录原因后继续处理其余行（不整体回滚）。
     */
    public StudentImportResultVO importStudents(Long teacherId, StudentImportRequest req) {
        List<StudentCreateRequest> rows = req == null || req.rows() == null ? List.of() : req.rows();
        List<StudentImportErrorVO> errors = new ArrayList<>();
        int success = 0;
        for (int i = 0; i < rows.size(); i++) {
            StudentCreateRequest row = rows.get(i);
            String name = row == null ? "" : (row.name() == null ? "" : row.name().trim());
            if (row != null && regionResolver.resolve(nvl(row.address())) == null) {
                errors.add(new StudentImportErrorVO(i + 2, name, "家庭住址无法解析出省市区，请填写完整的省/市/区地址"));
                continue;
            }
            try {
                rowTransactionTemplate.executeWithoutResult(status -> create(teacherId, row));
                success++;
            } catch (BizException ex) {
                errors.add(new StudentImportErrorVO(i + 2, name, ex.getMessage()));
            } catch (RuntimeException ex) {
                errors.add(new StudentImportErrorVO(i + 2, name, "导入失败：" + ex.getMessage()));
            }
        }
        return new StudentImportResultVO(rows.size(), success, errors);
    }

    /**
     * 学生建档请求的只读校验（建档与助手预览共用，不写库）：
     * 档案字段、收费标准、请求内重复学科、学科存在且启用。
     */
    public void validateCreateRequest(StudentCreateRequest req) {
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        validateProfile(req.name(), req.gender(), req.gradeCode(), req.address(),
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
    }

    // ------------------------------------------------------------------ 编辑档案

    /**
     * 编辑学生档案（§5.3）：可编辑任意状态学生；仅更新档案列，不改变 status / 单价 / 课程。
     * 归属校验失败（不存在或非本人）→ 40401。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentDetailVO update(Long teacherId, Long studentId, StudentUpdateRequest req) {
        Student existing = lockOwnedForUpdate(teacherId, studentId);
        validateUpdateRequest(req);
        String address = nvl(req.address());
        ResolvedAddress region = regionResolver.resolve(address);
        // 只 SET 档案列：不触碰 status / student_price / course
        int rows = studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, existing.getId())
                .set(Student::getName, req.name())
                .set(Student::getGender, normalizeGender(req.gender()))
                .set(Student::getGradeCode, req.gradeCode().trim())
                .set(Student::getAddress, address)
                .set(Student::getProvinceCode, resolved(region, ResolvedAddress::provinceCode))
                .set(Student::getProvinceName, resolved(region, ResolvedAddress::provinceName))
                .set(Student::getCityCode, resolved(region, ResolvedAddress::cityCode))
                .set(Student::getCityName, resolved(region, ResolvedAddress::cityName))
                .set(Student::getDistrictCode, resolved(region, ResolvedAddress::districtCode))
                .set(Student::getDistrictName, resolved(region, ResolvedAddress::districtName))
                .set(Student::getParentName, nvl(req.parentName()))
                .set(Student::getParentPhone, nvl(req.parentPhone()))
                .set(Student::getSchool, nvl(req.school()))
                .set(Student::getRemark, nvl(req.remark())));
        if (rows != 1) {
            throw BizException.notFound("学生");
        }
        return detail(teacherId, existing.getId());
    }

    /** 学生档案编辑请求的只读校验（编辑与助手预览共用，不写库）。 */
    public void validateUpdateRequest(StudentUpdateRequest req) {
        if (req == null) {
            throw BizException.param("body", "请求体不能为空");
        }
        validateProfile(req.name(), req.gender(), req.gradeCode(), req.address(),
                req.parentName(), req.parentPhone(), req.school(), req.remark());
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
        String gradeLabel = dictService.labelOf(DictType.GRADE, student.getGradeCode());
        return new StudentDetailVO(
                id, student.getName(), student.getGender(), Gender.labelOf(student.getGender()),
                student.getGradeCode(), gradeLabel,
                student.getStatus(), StudentStatus.labelOf(student.getStatus()),
                student.getParentName(), student.getParentPhone(), student.getSchool(),
                student.getAddress(), student.getProvinceCode(), student.getProvinceName(),
                student.getCityCode(), student.getCityName(), student.getDistrictCode(),
                student.getDistrictName(), student.getRemark(),
                prices, courses, summary,
                student.getCreatedAt(), student.getUpdatedAt());
    }

    // ------------------------------------------------------------------ 改单价

    /**
     * 改单价（§5.5）：归属校验（40401）→ 该生该学科 student_price 必须存在（否则 40401）→
     * 该生该学科课程必须存在（否则 40401）→ 更新 unit_price → 同事务写 STUDENT_PRICE_UPDATE 操作记录；
     * 不修改已生成收费单上的单价快照（bill_item），不影响已计费课次。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentPriceVO updatePrice(Long teacherId, Long studentId, Long subjectId, StudentPriceUpdateRequest req) {
        lockOwnedForUpdate(teacherId, studentId);
        Integer unitPrice = req == null ? null : req.unitPrice();
        validateUnitPrice(unitPrice, "unitPrice");

        StudentPrice price = subjectId == null ? null : studentPriceMapper.selectOne(
                new LambdaQueryWrapper<StudentPrice>()
                        .eq(StudentPrice::getStudentId, studentId)
                        .eq(StudentPrice::getSubjectId, subjectId));
        if (price == null) {
            throw BizException.notFound("收费标准");
        }
        long courseCount = courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .eq(Course::getSubjectId, subjectId));
        if (courseCount == 0L) {
            throw BizException.notFound("课程");
        }
        int rows = studentPriceMapper.update(null, new LambdaUpdateWrapper<StudentPrice>()
                .eq(StudentPrice::getId, price.getId())
                .eq(StudentPrice::getStudentId, studentId)
                .eq(StudentPrice::getSubjectId, subjectId)
                .set(StudentPrice::getUnitPrice, unitPrice));
        if (rows != 1) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生收费标准已变化，请刷新后重试");
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("originalUnitPrice", price.getUnitPrice());
        extra.put("newUnitPrice", unitPrice);
        operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.STUDENT, studentId,
                OperationAction.STUDENT_PRICE_UPDATE, null, null,
                "", toJson(extra), List.of(), null));

        Subject subject = subjectMapper.selectById(subjectId);
        return new StudentPriceVO(subjectId, subject == null ? "" : subject.getName(), unitPrice);
    }

    // ------------------------------------------------------------------ 退课结算

    /**
     * 退课整退结算（api-contract.md §5.6 / backend-design §3.3.1，D9，单事务）：
     * <ol>
     *   <li>归属/前置状态校验：仅 ACTIVE/PAUSED 可退课，否则 42206；</li>
     *   <li>逐张结算未取消的收费单：PAID 按未上节数生成退费单（金额为 0 不生成）；
     *       UNPAID 已上 0 节取消、已上大于 0 节按已上节数重算并保留未收；</li>
     *   <li>未计费（bill_id 为空）的已上课次按当前单价生成线下收取提示，缺少单价 42210；</li>
     *   <li>待入账折价逐条转未挂账退款；</li>
     *   <li>全部活课次退课作废；</li>
     *   <li>课程置结课、学生置退课，写主操作记录（附件只绑定主记录）。</li>
     * </ol>
     * 任一步异常整体回滚，不产生半结算状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO withdraw(Long teacherId, SourceClient source, Long studentId, StudentStateRequest req) {
        Student student = lockOwnedForUpdate(teacherId, studentId);
        String fromStatus = student.getStatus();
        if (!StudentStatus.ACTIVE.getCode().equals(fromStatus)
                && !StudentStatus.PAUSED.getCode().equals(fromStatus)) {
            throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED, "学生当前状态不允许退课");
        }
        StudentStateRequest request = req == null ? StudentStateRequest.empty() : req;

        // 课程映射（用于把课次经 course.subject_id 归到学科；含历史轮次）
        List<Course> studentCourses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId)
                .orderByAsc(Course::getId));
        Map<Long, Course> courseById = new HashMap<>();
        for (Course course : studentCourses) {
            courseById.put(course.getId(), course);
        }
        // 当前单价（未计费已上课次线下收取提示用）
        Map<Long, Integer> currentPriceBySubject = new HashMap<>();
        List<StudentPrice> currentPrices = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId));
        for (StudentPrice price : currentPrices) {
            if (price.getSubjectId() != null && price.getUnitPrice() != null) {
                currentPriceBySubject.put(price.getSubjectId(), price.getUnitPrice());
            }
        }

        List<RefundBriefVO> refunds = new ArrayList<>();
        List<Long> cancelledBillIds = new ArrayList<>();
        List<RecalculatedBillVO> recalculatedBills = new ArrayList<>();

        // 步骤 2：逐张结算收费单（按 month ASC, id ASC）
        settleBillsForWithdraw(teacherId, studentId, source, courseById, refunds, cancelledBillIds,
                recalculatedBills);

        // 步骤 3：未计费（bill_id 为空）的已上课次 → 线下收取提示（未上不提示收费）
        List<OfflineCollectLessonVO> offlineCollectLessons =
                collectOfflineCollectLessons(teacherId, studentId, courseById, currentPriceBySubject);

        // 步骤 4：未入账折价转未挂账退款（条件更新防重复）
        List<Long> refundPendingIds = new ArrayList<>();
        List<Lesson> pendingDeductions = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getDeductionState, DeductionState.PENDING.getCode())
                .gt(Lesson::getDeductionAmount, 0)
                .orderByAsc(Lesson::getId));
        for (Lesson lesson : pendingDeductions) {
            refundPendingService.createForLesson(lesson, source, null)
                    .ifPresent(pending -> refundPendingIds.add(pending.getId()));
        }

        // 步骤 5：全部活课次退课作废
        List<Lesson> liveLessons = lessonMapper.selectList(LessonQuery.live(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .orderByAsc(Lesson::getId)));
        int voidedLessonCount = 0;
        for (Lesson lesson : liveLessons) {
            String reason = "退课作废";
            if (lesson.getBillId() == null && LessonQuery.isTaught(lesson.getStatus())) {
                reason = "退课作废（未计费已上课次，按当前单价线下向家长收取）";
            }
            lessonStateService.voidForWithdraw(lesson, source, reason);
            voidedLessonCount++;
        }

        // 步骤 6：课程/学生/主日志
        List<Long> courseIds = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                        .eq(Course::getTeacherId, teacherId)
                        .eq(Course::getStudentId, studentId)
                        .eq(Course::getStatus, CourseStatus.ACTIVE.getCode())
                        .orderByAsc(Course::getId))
                .stream().map(Course::getId).toList();
        int closedCourses = courseMapper.update(null, new LambdaUpdateWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)
                .eq(Course::getStudentId, studentId)
                .eq(Course::getStatus, CourseStatus.ACTIVE.getCode())
                .set(Course::getStatus, CourseStatus.CLOSED.getCode()));
        if (closedCourses != courseIds.size()) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生课程状态已变化，请刷新后重试");
        }
        int studentRows = studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, studentId)
                .eq(Student::getStatus, fromStatus)
                .set(Student::getStatus, StudentStatus.WITHDRAWN.getCode()));
        if (studentRows != 1) {
            throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED, "学生当前状态不允许退课");
        }

        String requestedRemark = request.toMeta().remark();
        String logRemark = requestedRemark == null || requestedRemark.isBlank()
                ? "退课结算：生成退费单 " + refunds.size() + " 张；线下收取课次 " + offlineCollectLessons.size() + " 节"
                : requestedRemark;
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("refundCount", refunds.size());
        extra.put("voidedLessonCount", voidedLessonCount);
        extra.put("offlineCollectCount", offlineCollectLessons.size());
        extra.put("refundPendingCount", refundPendingIds.size());
        operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.STUDENT, studentId,
                OperationAction.STUDENT_WITHDRAW, fromStatus, StudentStatus.WITHDRAWN.getCode(),
                logRemark, toJson(extra), request.toMeta().attachmentIds(), source));

        WithdrawSettlementVO settlement = new WithdrawSettlementVO(
                refunds, cancelledBillIds, recalculatedBills, voidedLessonCount,
                offlineCollectLessons, refundPendingIds);
        return new StudentStateResultVO(
                studentId, fromStatus, StudentStatus.labelOf(fromStatus),
                StudentStatus.WITHDRAWN.getCode(), StudentStatus.labelOf(StudentStatus.WITHDRAWN.getCode()),
                courseIds, voidedLessonCount, settlement);
    }

    private void settleBillsForWithdraw(Long teacherId, Long studentId, SourceClient source,
                                        Map<Long, Course> courseById, List<RefundBriefVO> refunds,
                                        List<Long> cancelledBillIds, List<RecalculatedBillVO> recalculatedBills) {
        List<Bill> bills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStudentId, studentId)
                .in(Bill::getStatus, BillStatus.UNPAID.getCode(), BillStatus.PAID.getCode())
                .orderByAsc(Bill::getMonth)
                .orderByAsc(Bill::getId));
        for (Bill bill : bills) {
            List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                    .eq(BillItem::getBillId, bill.getId())
                    .orderByAsc(BillItem::getId));
            Map<String, Integer> taughtByLine = taughtCountByLine(teacherId, studentId, bill.getId(), courseById);
            if (BillStatus.PAID.getCode().equals(bill.getStatus())) {
                settlePaidBill(teacherId, studentId, source, bill, items, taughtByLine, refunds);
            } else {
                settleUnpaidBill(teacherId, studentId, source, bill, items, taughtByLine, cancelledBillIds,
                        recalculatedBills);
            }
        }
    }

    private void settlePaidBill(Long teacherId, Long studentId, SourceClient source, Bill bill,
                                List<BillItem> items, Map<String, Integer> taughtByLine,
                                List<RefundBriefVO> refunds) {
        List<RefundItem> refundItems = new ArrayList<>();
        int totalLessonCount = 0;
        for (BillItem item : items) {
            int billed = intValue(item.getLessonCount());
            int taught = taughtByLine.getOrDefault(
                    billLineKey(item.getSubjectId(), item.getSourceMonth()), 0);
            int unbilled = Math.max(0, billed - taught);
            if (unbilled <= 0) {
                continue;
            }
            int unitPrice = intValue(item.getUnitPrice());
            RefundItem refundItem = new RefundItem();
            refundItem.setSubjectId(item.getSubjectId());
            refundItem.setLessonCount(unbilled);
            refundItem.setUnitPrice(unitPrice);
            refundItem.setSubtotal(unbilled * unitPrice);
            refundItems.add(refundItem);
            totalLessonCount += unbilled;
        }
        int totalAmount = refundItems.stream()
                .mapToInt(item -> item.getSubtotal() == null ? 0 : item.getSubtotal())
                .sum();
        if (totalAmount > 0) {
            // Q42：退费单备注只写结算节数；REFUND_GENERATE 日志备注另带原收费单月份与金额
            String refundRemark = "学生退课，结算未上 " + totalLessonCount + " 节";
            String refundLogRemark = refundRemark
                    + "（原收费单 " + bill.getMonth() + "，金额 " + intValue(bill.getTotalAmount()) + " 分）";
            Refund refund = refundService.createRefund(
                    teacherId, studentId, bill, refundItems, refundRemark, refundLogRemark, source);
            refunds.add(new RefundBriefVO(refund.getId(), bill.getId(), bill.getMonth(), refund.getTotalAmount()));
        }
    }

    private void settleUnpaidBill(Long teacherId, Long studentId, SourceClient source, Bill bill,
                                  List<BillItem> items, Map<String, Integer> taughtByLine,
                                  List<Long> cancelledBillIds, List<RecalculatedBillVO> recalculatedBills) {
        int taughtTotal = taughtByLine.values().stream().mapToInt(Integer::intValue).sum();
        int oldTotalAmount = intValue(bill.getTotalAmount());
        if (taughtTotal == 0) {
            int cancelRows = billMapper.update(null, new LambdaUpdateWrapper<Bill>()
                    .eq(Bill::getId, bill.getId())
                    .eq(Bill::getTeacherId, teacherId)
                    .eq(Bill::getStatus, BillStatus.UNPAID.getCode())
                    .set(Bill::getStatus, BillStatus.CANCELLED.getCode()));
            if (cancelRows != 1) {
                throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "收费单状态已变化，请刷新后重试");
            }
            operationLogger.write(new OperationWriteCommand(
                    teacherId, studentId, OperationObjectType.BILL, bill.getId(),
                    OperationAction.BILL_CANCEL, BillStatus.UNPAID.getCode(), BillStatus.CANCELLED.getCode(),
                    "退课取消：已上 0 节", null, List.of(), source));
            cancelledBillIds.add(bill.getId());
            return;
        }
        int subtotalSum = 0;
        List<BillItemVO> itemVOs = new ArrayList<>();
        for (BillItem item : items) {
            int taught = taughtByLine.getOrDefault(
                    billLineKey(item.getSubjectId(), item.getSourceMonth()), 0);
            int unitPrice = intValue(item.getUnitPrice());
            int subtotal = taught * unitPrice;
            int itemRows = billItemMapper.update(null, new LambdaUpdateWrapper<BillItem>()
                    .eq(BillItem::getId, item.getId())
                    .set(BillItem::getLessonCount, taught)
                    .set(BillItem::getSubtotal, subtotal));
            if (itemRows != 1) {
                throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "收费单明细已变化，请刷新后重试");
            }
            subtotalSum += subtotal;
            itemVOs.add(new BillItemVO(item.getId(), item.getSubjectId(), subjectName(item.getSubjectId()),
                    item.getItemType(), BillItemType.labelOf(item.getItemType()), item.getSourceMonth(),
                    taught, unitPrice, subtotal));
        }
        int deductionTotal = billDeductionTotal(bill.getId());
        int newTotalAmount = Math.max(0, subtotalSum - deductionTotal);
        int recalcRows = billMapper.update(null, new LambdaUpdateWrapper<Bill>()
                .eq(Bill::getId, bill.getId())
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, BillStatus.UNPAID.getCode())
                .set(Bill::getTotalAmount, newTotalAmount)
                .set(Bill::getStatus, BillStatus.UNPAID.getCode())
                .set(Bill::getPaidDate, null));
        if (recalcRows != 1) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "收费单状态已变化，请刷新后重试");
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("oldTotalAmount", oldTotalAmount);
        extra.put("newTotalAmount", newTotalAmount);
        extra.put("taughtCount", taughtTotal);
        operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.BILL, bill.getId(),
                OperationAction.BILL_WITHDRAW_RECALC, BillStatus.UNPAID.getCode(), BillStatus.UNPAID.getCode(),
                "退课重算：收费单 " + bill.getMonth() + " 已上 " + taughtTotal
                        + " 节，原金额 " + oldTotalAmount + " → 新金额 " + newTotalAmount,
                toJson(extra), List.of(), source));
        recalculatedBills.add(new RecalculatedBillVO(
                bill.getId(), bill.getMonth(), oldTotalAmount, newTotalAmount, itemVOs));
    }

    private List<OfflineCollectLessonVO> collectOfflineCollectLessons(Long teacherId, Long studentId,
                                                                     Map<Long, Course> courseById,
                                                                     Map<Long, Integer> currentPriceBySubject) {
        List<OfflineCollectLessonVO> offlineCollectLessons = new ArrayList<>();
        List<Lesson> unbilledDatedLessons = lessonMapper.selectList(LessonQuery.datedActive(
                new LambdaQueryWrapper<Lesson>()
                        .eq(Lesson::getTeacherId, teacherId)
                        .eq(Lesson::getStudentId, studentId)
                        .isNull(Lesson::getBillId)
                        .orderByAsc(Lesson::getId)));
        for (Lesson lesson : unbilledDatedLessons) {
            if (!LessonQuery.isTaught(lesson.getStatus())) {
                continue;
            }
            Course course = courseById.get(lesson.getCourseId());
            Long subjectId = course == null ? null : course.getSubjectId();
            Integer unitPrice = subjectId == null ? null : currentPriceBySubject.get(subjectId);
            if (unitPrice == null) {
                throw BizException.of(ErrorCode.PRICE_MISSING,
                        "学生缺少学科收费标准，无法计算未计费课次线下收取金额");
            }
            offlineCollectLessons.add(new OfflineCollectLessonVO(
                    lesson.getId(), lesson.getLessonDate(), subjectId, subjectName(subjectId), unitPrice));
        }
        return offlineCollectLessons;
    }

    /** 按 (subject_id|source_month) 统计某收费单已上课次（数据隔离限定 teacher + student）。 */
    private Map<String, Integer> taughtCountByLine(Long teacherId, Long studentId, Long billId,
                                                   Map<Long, Course> courseById) {
        Map<String, Integer> counts = new HashMap<>();
        List<Lesson> lessons = lessonMapper.selectList(LessonQuery.taught(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getBillId, billId)
                .orderByAsc(Lesson::getId)));
        for (Lesson lesson : lessons) {
            Course course = courseById.get(lesson.getCourseId());
            if (course == null || course.getSubjectId() == null) {
                continue;
            }
            counts.merge(billLineKey(course.getSubjectId(), lesson.getBelongMonth()), 1, Integer::sum);
        }
        return counts;
    }

    private int billDeductionTotal(Long billId) {
        List<BillDeduction> deductions = billDeductionMapper.selectList(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, billId));
        int total = 0;
        for (BillDeduction deduction : deductions) {
            total += intValue(deduction.getDeductionAmount());
        }
        return total;
    }

    private String subjectName(Long subjectId) {
        if (subjectId == null) {
            return null;
        }
        Subject subject = subjectMapper.selectById(subjectId);
        return subject == null ? null : subject.getName();
    }

    private static String billLineKey(Long subjectId, String sourceMonth) {
        return subjectId + "|" + (sourceMonth == null ? "" : sourceMonth);
    }

    private String toJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("操作记录 extra 序列化失败", ex);
        }
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    // ------------------------------------------------------------------ 归属校验

    /**
     * 写链路归属校验：先取教师锁，再锁定学生主键行并读取最新状态，最后校验当前教师仍拥有该学生。
     */
    public Student lockOwnedForUpdate(Long teacherId, Long studentId) {
        teacherWriteLock.lock(teacherId);
        Student student = studentId == null ? null : studentMapper.selectForUpdate(studentId);
        if (student == null) {
            throw BizException.notFound("学生");
        }
        Long owned = courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)
                .eq(Course::getStudentId, studentId));
        if (owned == null || owned <= 0L) {
            throw BizException.notFound("学生");
        }
        return student;
    }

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
        StudentSummaryRow row = studentQueryMapper.selectSummary(teacherId, studentId,
                LessonQuery.LIVE, LessonQuery.TAUGHT,
                LessonStatus.COMPLETED.getCode(), LessonStatus.PARTIAL.getCode(),
                LessonStatus.PENDING.getCode(), LessonStatus.DEFERRED_PENDING.getCode());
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

    /** 按预制行政区划解析地址并写入学生独立省市区字段；解析不出则留空。 */
    private void applyResolvedAddress(Student student, String address) {
        student.setAddress(address);
        ResolvedAddress region = regionResolver.resolve(address);
        student.setProvinceCode(resolved(region, ResolvedAddress::provinceCode));
        student.setProvinceName(resolved(region, ResolvedAddress::provinceName));
        student.setCityCode(resolved(region, ResolvedAddress::cityCode));
        student.setCityName(resolved(region, ResolvedAddress::cityName));
        student.setDistrictCode(resolved(region, ResolvedAddress::districtCode));
        student.setDistrictName(resolved(region, ResolvedAddress::districtName));
    }

    private static String resolved(ResolvedAddress region, java.util.function.Function<ResolvedAddress, String> getter) {
        return region == null ? "" : getter.apply(region);
    }

    // ------------------------------------------------------------------ 校验与归一化

    /** 服务层兜底校验档案字段（Controller 已由 @Valid 触发，直接调用服务时同样生效）。 */
    private void validateProfile(String name, String gender, String gradeCode, String address,
                                 String parentName, String parentPhone, String school, String remark) {
        if (name == null || name.isBlank()) {
            throw BizException.param("name", "学生姓名不能为空");
        }
        if (name.length() > NAME_MAX) {
            throw BizException.param("name", "学生姓名长度须为 1–20 个字符");
        }
        normalizeGender(gender);
        dictService.requireEnabled(DictType.GRADE, gradeCode, "gradeCode", "请选择有效的年级");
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
