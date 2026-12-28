package com.css.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.common.enums.CourseStatus;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.enums.StudentStatus;
import com.css.common.log.OperationLogger;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.entity.OperationLog;
import com.css.common.dict.DictService;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonStateService;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentReopenRequest;
import com.css.student.dto.StudentStateRequest;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.student.vo.StudentStateResultVO;
import com.css.student.vo.WithdrawSettlementVO;
import com.css.subject.service.SubjectService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 学生状态机（api-contract.md §5.6 / backend-design §3.3）：
 * 结课、暂停、恢复、复课；退课（含整退结算）由 {@link StudentService#withdraw} 实现。
 * <p>每次流转在单事务内写主对象操作记录（objectType=STUDENT），附件仅绑定该条主记录；
 * 暂停/恢复联动课次经 {@link LessonStateService} 逐条留痕，课程仅在结课/退课/复课时联动。</p>
 */
@Service
public class StudentStateService {

    private final StudentService studentService;
    private final StudentMapper studentMapper;
    private final CourseMapper courseMapper;
    private final LessonMapper lessonMapper;
    private final LessonStateService lessonStateService;
    private final StudentPriceMapper studentPriceMapper;
    private final SubjectService subjectService;
    private final OperationLogger operationLogger;
    private final OperationLogMapper operationLogMapper;
    private final DictService dictService;

    public StudentStateService(StudentService studentService,
                               StudentMapper studentMapper,
                               CourseMapper courseMapper,
                               LessonMapper lessonMapper,
                               LessonStateService lessonStateService,
                               StudentPriceMapper studentPriceMapper,
                               SubjectService subjectService,
                               OperationLogger operationLogger,
                               OperationLogMapper operationLogMapper,
                               DictService dictService) {
        this.studentService = studentService;
        this.studentMapper = studentMapper;
        this.courseMapper = courseMapper;
        this.lessonMapper = lessonMapper;
        this.lessonStateService = lessonStateService;
        this.studentPriceMapper = studentPriceMapper;
        this.subjectService = subjectService;
        this.operationLogger = operationLogger;
        this.operationLogMapper = operationLogMapper;
        this.dictService = dictService;
    }

    // ------------------------------------------------------------------ 结课

    /**
     * 结课（§5.6）：仅 ACTIVE；学生 → CLOSED、名下 ACTIVE 课程 → CLOSED；写 STUDENT_CLOSE。
     * 不触碰课次、不生成退费单、不生成收付。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO close(Long teacherId, SourceClient source, Long studentId,
                                      StudentStateRequest req) {
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        String fromStatus = student.getStatus();
        assertCurrentStatus(fromStatus, StudentStatus.ACTIVE, "结课");
        StudentStateRequest request = req == null ? StudentStateRequest.empty() : req;

        List<Long> courseIds = activeCourseIds(teacherId, studentId);
        int closedCourses = courseMapper.update(null, new LambdaUpdateWrapper<Course>()
                .eq(Course::getTeacherId, teacherId)
                .eq(Course::getStudentId, studentId)
                .eq(Course::getStatus, CourseStatus.ACTIVE.getCode())
                .set(Course::getStatus, CourseStatus.CLOSED.getCode()));
        if (closedCourses != courseIds.size()) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生课程状态已变化，请刷新后重试");
        }
        updateStudentStatus(studentId, fromStatus, StudentStatus.CLOSED);

        writeStudentLog(teacherId, studentId, OperationAction.STUDENT_CLOSE,
                fromStatus, StudentStatus.CLOSED.getCode(), request.toMeta(), source);
        return result(studentId, fromStatus, StudentStatus.CLOSED, courseIds, 0, null);
    }

    // ------------------------------------------------------------------ 暂停

    /**
     * 暂停（§5.6）：仅 ACTIVE；该生 PENDING 且未暂停待排的课次逐条标记 paused_pending=1 并写 LESSON_PAUSE_PENDING；
     * 课程不变、不退款；写 STUDENT_PAUSE。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO pause(Long teacherId, SourceClient source, Long studentId,
                                      StudentStateRequest req) {
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        String fromStatus = student.getStatus();
        assertCurrentStatus(fromStatus, StudentStatus.ACTIVE, "暂停");
        StudentStateRequest request = req == null ? StudentStateRequest.empty() : req;
        String reasonType = dictService.requireAttendanceReasonType(request.reasonType());
        String reasonDetail = dictService.requireAttendanceReasonDetail(request.reasonDetail());
        OpMeta rawPauseMeta = request.toPauseMeta();
        OpMeta pauseMeta = new OpMeta(rawPauseMeta.remark(), rawPauseMeta.attachmentIds(),
                reasonType, reasonDetail, null);

        updateStudentStatus(studentId, fromStatus, StudentStatus.PAUSED);
        Long pauseLogId = writeStudentLog(teacherId, studentId, OperationAction.STUDENT_PAUSE,
                fromStatus, StudentStatus.PAUSED.getCode(), pauseMeta, source);
        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getStatus, LessonStatus.PENDING.getCode())
                .eq(Lesson::getPausedPending, false)
                .orderByAsc(Lesson::getId));
        for (Lesson lesson : lessons) {
            lessonStateService.markPausePending(lesson, source, reasonType, reasonDetail, pauseLogId);
        }

        return result(studentId, fromStatus, StudentStatus.PAUSED,
                activeCourseIds(teacherId, studentId), lessons.size(), null);
    }

    // ------------------------------------------------------------------ 恢复

    /**
     * 恢复（§5.6）：仅 PAUSED；该生 PENDING 且 paused_pending=1 的课次逐条清标记转 DEFERRED_PENDING
     * （保留 bill_id 与原 belong_month）并写 LESSON_PAUSE_RESUME；写 STUDENT_RESUME。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO resume(Long teacherId, SourceClient source, Long studentId,
                                       StudentStateRequest req) {
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        String fromStatus = student.getStatus();
        assertCurrentStatus(fromStatus, StudentStatus.PAUSED, "恢复");
        StudentStateRequest request = req == null ? StudentStateRequest.empty() : req;

        updateStudentStatus(studentId, fromStatus, StudentStatus.ACTIVE);
        OperationLog pauseLog = operationLogMapper.selectOne(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getTeacherId, teacherId)
                .eq(OperationLog::getStudentId, studentId)
                .eq(OperationLog::getObjectType, OperationObjectType.STUDENT.getCode())
                .eq(OperationLog::getAction, OperationAction.STUDENT_PAUSE.getCode())
                .orderByDesc(OperationLog::getCreatedAt)
                .orderByDesc(OperationLog::getId)
                .last("LIMIT 1"));
        String reasonType = pauseLog == null ? null : pauseLog.getReasonType();
        String reasonDetail = pauseLog == null ? null : pauseLog.getReasonDetail();
        Long reasonSourceLogId = pauseLog == null ? null : pauseLog.getId();
        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getStatus, LessonStatus.PENDING.getCode())
                .eq(Lesson::getPausedPending, true)
                .orderByAsc(Lesson::getId));
        for (Lesson lesson : lessons) {
            lessonStateService.resumePausedToDeferred(lesson, source, reasonType, reasonDetail, reasonSourceLogId);
        }

        writeStudentLog(teacherId, studentId, OperationAction.STUDENT_RESUME,
                fromStatus, StudentStatus.ACTIVE.getCode(), request.toMeta(), source);
        return result(studentId, fromStatus, StudentStatus.ACTIVE,
                activeCourseIds(teacherId, studentId), lessons.size(), null);
    }

    // ------------------------------------------------------------------ 复课

    /**
     * 复课（§5.6）：仅 WITHDRAWN；按请求 prices 逐学科校验学科可用后 upsert 当前单价，
     * 并新建课程 round = 该生该学科 max(round)+1、status=ACTIVE；写 STUDENT_REOPEN。
     * 旧收费单/退费单/课次不追溯不改写，不生成课次。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentStateResultVO reopen(Long teacherId, SourceClient source, Long studentId,
                                       StudentReopenRequest req) {
        Student student = studentService.lockOwnedForUpdate(teacherId, studentId);
        String fromStatus = student.getStatus();
        assertCurrentStatus(fromStatus, StudentStatus.WITHDRAWN, "复课");
        validateReopenRequest(req);

        // 前置校验全部学科（失败不留任何数据）
        for (PriceItemRequest item : req.prices()) {
            subjectService.getEnabledOrThrow(item.subjectId());
        }

        List<Long> newCourseIds = new ArrayList<>();
        for (PriceItemRequest item : req.prices()) {
            StudentPrice existing = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                    .eq(StudentPrice::getStudentId, studentId)
                    .eq(StudentPrice::getSubjectId, item.subjectId())
                    .last("LIMIT 1"));
            if (existing == null) {
                StudentPrice price = new StudentPrice();
                price.setStudentId(studentId);
                price.setSubjectId(item.subjectId());
                price.setUnitPrice(item.unitPrice());
                try {
                    studentPriceMapper.insert(price);
                } catch (DuplicateKeyException ex) {
                    int priceRows = studentPriceMapper.update(null, new LambdaUpdateWrapper<StudentPrice>()
                            .eq(StudentPrice::getStudentId, studentId)
                            .eq(StudentPrice::getSubjectId, item.subjectId())
                            .set(StudentPrice::getUnitPrice, item.unitPrice()));
                    if (priceRows != 1) {
                        throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生收费标准已变化，请刷新后重试");
                    }
                }
            } else {
                int priceRows = studentPriceMapper.update(null, new LambdaUpdateWrapper<StudentPrice>()
                        .eq(StudentPrice::getId, existing.getId())
                        .set(StudentPrice::getUnitPrice, item.unitPrice()));
                if (priceRows != 1) {
                    throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生收费标准已变化，请刷新后重试");
                }
            }

            Course lastCourse = courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                    .eq(Course::getStudentId, studentId)
                    .eq(Course::getSubjectId, item.subjectId())
                    .orderByDesc(Course::getRound)
                    .last("LIMIT 1"));
            int nextRound = lastCourse == null || lastCourse.getRound() == null
                    ? 1 : lastCourse.getRound() + 1;
            Course course = new Course();
            course.setTeacherId(teacherId);
            course.setStudentId(studentId);
            course.setSubjectId(item.subjectId());
            course.setStatus(CourseStatus.ACTIVE.getCode());
            course.setRound(nextRound);
            courseMapper.insert(course);
            newCourseIds.add(course.getId());
        }

        updateStudentStatus(studentId, fromStatus, StudentStatus.ACTIVE);
        OpMeta meta = req.toMeta();
        writeStudentLog(teacherId, studentId, OperationAction.STUDENT_REOPEN,
                fromStatus, StudentStatus.ACTIVE.getCode(), meta, source);
        return result(studentId, fromStatus, StudentStatus.ACTIVE, newCourseIds, 0, null);
    }

    // ------------------------------------------------------------------ 内部工具

    private void validateReopenRequest(StudentReopenRequest req) {
        if (req == null || req.prices() == null || req.prices().isEmpty()) {
            throw BizException.param("prices", "收费标准不能为空");
        }
        Set<Long> subjectIds = new LinkedHashSet<>();
        for (int i = 0; i < req.prices().size(); i++) {
            PriceItemRequest item = req.prices().get(i);
            if (item == null) {
                throw BizException.param("prices[" + i + "]", "收费标准项不能为空");
            }
            if (item.subjectId() == null) {
                throw BizException.param("prices[" + i + "].subjectId", "学科不能为空");
            }
            if (!subjectIds.add(item.subjectId())) {
                throw BizException.param("prices[" + i + "].subjectId", "收费标准学科不能重复");
            }
            if (item.unitPrice() == null) {
                throw BizException.param("prices[" + i + "].unitPrice", "单价不能为空");
            }
            if (item.unitPrice() < PriceItemRequest.UNIT_PRICE_MIN) {
                throw BizException.param("prices[" + i + "].unitPrice", "单价必须大于等于 1 分");
            }
            if (item.unitPrice() > PriceItemRequest.UNIT_PRICE_MAX) {
                throw BizException.param("prices[" + i + "].unitPrice", "单价不能超过 9999900 分");
            }
        }
    }

    private void assertCurrentStatus(String current, StudentStatus expected, String actionLabel) {
        if (!expected.getCode().equals(current)) {
            throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED,
                    "学生当前状态不允许" + actionLabel);
        }
    }

    private List<Long> activeCourseIds(Long teacherId, Long studentId) {
        return courseMapper.selectList(new LambdaQueryWrapper<Course>()
                        .eq(Course::getTeacherId, teacherId)
                        .eq(Course::getStudentId, studentId)
                        .eq(Course::getStatus, CourseStatus.ACTIVE.getCode())
                        .orderByAsc(Course::getId))
                .stream().map(Course::getId).toList();
    }

    private void updateStudentStatus(Long studentId, String expectedStatus, StudentStatus status) {
        int rows = studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, studentId)
                .eq(Student::getStatus, expectedStatus)
                .set(Student::getStatus, status.getCode()));
        if (rows != 1) {
            throw BizException.of(ErrorCode.STUDENT_STATUS_NOT_ALLOWED, "学生当前状态不允许该操作");
        }
    }

    private Long writeStudentLog(Long teacherId, Long studentId, OperationAction action,
                                 String fromStatus, String toStatus, OpMeta meta, SourceClient source) {
        return operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.STUDENT, studentId, action,
                fromStatus, toStatus, meta.remark(), null, meta.attachmentIds(), source,
                meta.reasonType(), meta.reasonDetail(), meta.reasonSourceLogId()));
    }

    private StudentStateResultVO result(Long studentId, String fromStatus, StudentStatus toStatus,
                                        List<Long> courseIds, Integer affectedLessonCount,
                                        WithdrawSettlementVO settlement) {
        return new StudentStateResultVO(
                studentId, fromStatus, StudentStatus.labelOf(fromStatus),
                toStatus.getCode(), StudentStatus.labelOf(toStatus.getCode()),
                courseIds, affectedLessonCount, settlement);
    }
}
