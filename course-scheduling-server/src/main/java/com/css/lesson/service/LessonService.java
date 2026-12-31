package com.css.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.common.enums.DeductionState;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.LessonStatusView;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.dict.DictService;
import com.css.common.log.OperationLogService;
import com.css.common.log.dto.LessonNoteCommand;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.lesson.dto.LessonBackfillRequest;
import com.css.lesson.dto.LessonCompleteRequest;
import com.css.lesson.dto.LessonCorrectRequest;
import com.css.lesson.dto.LessonLeaveRequest;
import com.css.lesson.dto.LessonLegacyQuery;
import com.css.lesson.dto.LessonNoteBatchRequest;
import com.css.lesson.dto.LessonNoteRequest;
import com.css.lesson.dto.LessonPartialRequest;
import com.css.lesson.dto.LessonQueryParam;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
import com.css.lesson.mapper.LessonListQuery;
import com.css.lesson.mapper.LessonListRow;
import com.css.lesson.mapper.LessonLegacyMapper;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.mapper.LessonNoteMapper;
import com.css.lesson.vo.LessonActionVO;
import com.css.lesson.vo.LessonDetailVO;
import com.css.lesson.vo.LessonListItemVO;
import com.css.lesson.vo.LessonNoteVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;

/**
 * 课次查询与操作服务（tasks 5.1 / 5.3 / 5.4，backend-design §3.5.3）：
 * <ul>
 *   <li>列表（日期/学生/学科/状态筛选、分页，默认排除死记录）与详情（快照、实上/少上时长、课后记录、操作记录）；</li>
 *   <li>完成 / 部分上课 / 请假（先做归属 + 可操作时间范围校验，再委托 {@link LessonStateService}）；</li>
 *   <li>后台纠错（仅 已完成/部分上课 ↔ 请假，无日期范围限制）；</li>
 *   <li>课后记录补录（POST）与修改（PUT），每课次最多一条。</li>
 * </ul>
 */
@Service
public class LessonService {

    /** 严格日期格式 YYYY-MM-DD，非法抛 40002。 */
    private static final DateTimeFormatter STRICT_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);

    private final LessonMapper lessonMapper;
    private final LessonLegacyMapper lessonLegacyMapper;
    private final LessonNoteMapper lessonNoteMapper;
    private final LessonStateService lessonStateService;
    private final OperationLogService operationLogService;
    private final TeacherWriteLock teacherWriteLock;
    private final LessonTransitionRules transitionRules;
    private final DictService dictService;

    public LessonService(LessonMapper lessonMapper,
                         LessonLegacyMapper lessonLegacyMapper,
                         LessonNoteMapper lessonNoteMapper,
                         LessonStateService lessonStateService,
                         OperationLogService operationLogService,
                         TeacherWriteLock teacherWriteLock,
                         LessonTransitionRules transitionRules,
                         DictService dictService) {
        this.lessonMapper = lessonMapper;
        this.lessonLegacyMapper = lessonLegacyMapper;
        this.lessonNoteMapper = lessonNoteMapper;
        this.lessonStateService = lessonStateService;
        this.operationLogService = operationLogService;
        this.teacherWriteLock = teacherWriteLock;
        this.transitionRules = transitionRules;
        this.dictService = dictService;
    }

    // ------------------------------------------------------------------ 5.1 查询

    /** {@link #page} 的别名（任务描述中的 list 口径）。 */
    public PageResult<LessonListItemVO> list(Long teacherId, LessonQueryParam param) {
        return page(teacherId, param);
    }

    /**
     * 课次列表（api-contract.md §7.1）：默认仅活记录（LessonQuery.LIVE），指定 status 时以 status 为准
     * （支持派生码 PAUSED_PENDING = PENDING 且 pausedPending=true）；跨教师自然为空。
     */
    public PageResult<LessonListItemVO> page(Long teacherId, LessonQueryParam param) {
        LessonQueryParam p = param == null ? LessonQueryParam.empty() : param;
        String rawKeyword = p.keyword();
        if (rawKeyword != null && rawKeyword.trim().length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        int page = p.page() == null ? 1 : p.page();
        int size = p.size() == null ? 20 : p.size();
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }

        LessonListQuery query = new LessonListQuery();
        query.setTeacherId(teacherId);

        if (hasText(p.month())) {
            YearMonth ym = MonthUtil.parseMonth(p.month().trim());
            query.setMonthStart(ym.atDay(1));
            query.setMonthEnd(ym.atEndOfMonth());
        }
        LocalDate startDate = parseDate(p.startDate(), "startDate");
        LocalDate endDate = parseDate(p.endDate(), "endDate");
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw BizException.param("startDate", "开始日期不能晚于结束日期");
        }
        query.setStartDate(startDate);
        query.setEndDate(endDate);
        query.setStudentId(p.studentId());
        query.setKeyword(hasText(p.keyword()) ? p.keyword().trim() : null);
        query.setSubjectId(p.subjectId());

        if (hasText(p.status())) {
            String status = p.status().trim();
            if (LessonStatusView.PAUSED_PENDING.equals(status)) {
                query.setStatusCode(LessonStatus.PENDING.getCode());
                query.setPausedOnly(true);
            } else {
                query.setStatusCode(LessonStatus.of(status).getCode());
            }
        } else if (!Boolean.TRUE.equals(p.includeDead())) {
            query.setLiveOnly(true);
            query.setLiveStatuses(LessonQuery.LIVE);
        }

        Page<LessonListRow> mpPage = new Page<>(page, size);
        IPage<LessonListRow> result = lessonMapper.selectPageRows(mpPage, query);
        List<LessonListItemVO> list = result.getRecords().stream().map(LessonService::toListItem).toList();
        return PageResult.of(list, result.getTotal(), page, size);
    }

    /**
     * 课次详情（api-contract.md §7.2）：列表项全部字段 + 时段快照/实上少上/折价 + note + operationLogs（倒序）。
     * 不存在或非当前教师 → 40401。
     */
    public LessonDetailVO detail(Long teacherId, Long lessonId) {
        LessonListRow row = selectRow(teacherId, lessonId);
        if (row == null) {
            throw BizException.notFound("课次");
        }
        LessonListItemVO item = toListItem(row);
        LessonNote note = findNote(lessonId);
        LessonNoteVO noteVO = note == null ? null : toNoteVO(note);
        List<OperationLogVO> logs = operationLogService.listByObject(OperationObjectType.LESSON, lessonId, teacherId);
        return LessonDetailVO.of(item, noteVO, logs);
    }

    /**
     * 批量取课后记录（api-contract.md §7.2.1）：只返回当前教师名下且已有课后记录的课次，按 lessonId 升序。
     * 跨教师 / 不存在的课次静默忽略；无记录不占位（前端以返回列表覆盖缓存）。
     */
    public List<LessonNoteVO> listNotes(Long teacherId, LessonNoteBatchRequest req) {
        if (req == null || req.lessonIds() == null || req.lessonIds().isEmpty()) {
            return List.of();
        }
        List<Long> requested = req.lessonIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (requested.isEmpty()) {
            return List.of();
        }
        List<Lesson> owned = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .in(Lesson::getId, requested));
        if (owned == null || owned.isEmpty()) {
            return List.of();
        }
        List<Long> ownedIds = owned.stream().map(Lesson::getId).sorted().toList();
        List<LessonNote> notes = lessonNoteMapper.selectList(new LambdaQueryWrapper<LessonNote>()
                .in(LessonNote::getLessonId, ownedIds)
                .orderByAsc(LessonNote::getLessonId));
        return notes == null ? List.of()
                : notes.stream().map(LessonService::toNoteVO).toList();
    }

    // ------------------------------------------------------------------ 5.3 完成 / 部分上课 / 请假

    /**
     * 完成（api-contract.md §7.3.1）：仅本月内 ≤ 今天或上月漏点的未暂停 PENDING 课次；PENDING → COMPLETED。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO complete(Long teacherId, SourceClient source, Long lessonId, LessonCompleteRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        assertOperableNow(lesson);
        LessonCompleteRequest r = req == null ? new LessonCompleteRequest(null, null, null) : req;
        OpMeta meta = r.toMeta();
        LessonNoteCommand note = r.note() == null ? null : r.note().toCommand();
        lessonStateService.complete(lesson, source, meta, note);
        return new LessonActionVO(detail(teacherId, lessonId), null, null);
    }

    /**
     * 部分上课（api-contract.md §7.3.2）：仅本月内 ≤ 今天或上月漏点的未暂停 PENDING 课次；PENDING → PARTIAL，
     * 计算少上时长与折价（四舍五入到分）。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO partial(Long teacherId, SourceClient source, Long lessonId, LessonPartialRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        assertOperableNow(lesson);
        if (req == null || req.actualMinutes() == null) {
            throw BizException.param("actualMinutes", "实上时长不能为空");
        }
        transitionRules.validateActualMinutes(lesson, req.actualMinutes());
        OpMeta meta = req.toMeta();
        LessonNoteCommand note = req.note() == null ? null : req.note().toCommand();
        lessonStateService.partial(lesson, source, meta, req.actualMinutes(), note);
        return new LessonActionVO(detail(teacherId, lessonId), null, null);
    }

    /**
     * 请假（api-contract.md §7.3.3）：仅本月内 ≤ 今天或上月漏点的未暂停 PENDING 课次；
     * 原课次 LEAVE + 新建 DEFERRED_PENDING 顺延待排（继承 bill_id / origin_lesson_id）。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO leave(Long teacherId, SourceClient source, Long lessonId, LessonLeaveRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        assertOperableNow(lesson);
        LessonLeaveRequest r = req == null ? new LessonLeaveRequest(null, null) : req;
        String reasonType = dictService.requireAttendanceReasonType(r.reasonType());
        String reasonDetail = dictService.requireAttendanceReasonDetail(r.reasonDetail());
        OpMeta rawMeta = r.toMeta();
        OpMeta meta = new OpMeta(rawMeta.remark(), rawMeta.attachmentIds(), reasonType, reasonDetail, null);
        LessonStateService.DeferredResult result = lessonStateService.leave(lesson, source, meta);
        return new LessonActionVO(detail(teacherId, lessonId), result.deferred().getId(), null);
    }

    // ------------------------------------------------------------------ 5.2 历史遗留待上课补录

    /**
     * 管理端历史遗留待上课列表：当前教师、PENDING、未暂停待排、日期早于上月第一天；
     * 学生/学科/关键词筛选在 SQL 内完成后由 MyBatis-Plus 分页。
     */
    public PageResult<LessonListItemVO> pageLegacyPending(Long teacherId, LessonLegacyQuery param) {
        LessonLegacyQuery p = param == null ? new LessonLegacyQuery(null, null, null, null, null) : param;
        String rawKeyword = p.keyword();
        if (rawKeyword != null && rawKeyword.trim().length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        int page = p.page() == null ? 1 : p.page();
        int size = p.size() == null ? 20 : p.size();
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
        LocalDate cutoff = legacyCutoff(DateTimeUtil.today());
        Page<LessonListRow> mpPage = new Page<>(page, size);
        IPage<LessonListRow> result = lessonLegacyMapper.selectLegacyPending(
                mpPage,
                teacherId,
                cutoff,
                p.studentId(),
                p.subjectId(),
                hasText(p.keyword()) ? p.keyword().trim() : null);
        List<LessonListItemVO> list = result.getRecords().stream().map(LessonService::toListItem).toList();
        return PageResult.of(list, result.getTotal(), page, size);
    }

    /**
     * 历史遗留待上课补录：仅管理后台来源；重新校验归属与资格后复用既有完成/部分上课/请假流转。
     * 备注说明由请求校验保证非空，部分上课的实上时长与请假原因由服务层校验。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO backfill(Long teacherId, SourceClient source, Long lessonId, LessonBackfillRequest req) {
        if (source != SourceClient.WEB_ADMIN) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅管理后台可执行历史遗留补录");
        }
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        assertLegacyBackfillEligible(lesson);
        if (req == null || !hasText(req.remark())) {
            throw BizException.param("remark", "补录备注说明不能为空");
        }
        if (!hasText(req.targetStatus())) {
            throw BizException.param("targetStatus", "目标状态不能为空");
        }
        String target = req.targetStatus().trim();
        OpMeta meta = req.toMeta();
        LessonNoteCommand note = req.note() == null ? null : req.note().toCommand();
        if (LessonStatus.COMPLETED.getCode().equals(target)) {
            lessonStateService.complete(lesson, source, meta, note);
            return new LessonActionVO(detail(teacherId, lessonId), null, null);
        }
        if (LessonStatus.PARTIAL.getCode().equals(target)) {
            if (req.actualMinutes() == null) {
                throw BizException.param("actualMinutes", "补录部分上课时实上时长不能为空");
            }
            transitionRules.validateActualMinutes(lesson, req.actualMinutes());
            lessonStateService.partial(lesson, source, meta, req.actualMinutes(), note);
            return new LessonActionVO(detail(teacherId, lessonId), null, null);
        }
        if (LessonStatus.LEAVE.getCode().equals(target)) {
            String reasonType = dictService.requireAttendanceReasonType(req.reasonType());
            String reasonDetail = dictService.requireAttendanceReasonDetail(req.reasonDetail());
            meta = new OpMeta(meta.remark(), meta.attachmentIds(), reasonType, reasonDetail, null);
            LessonStateService.DeferredResult result = lessonStateService.leave(lesson, source, meta);
            return new LessonActionVO(detail(teacherId, lessonId), result.deferred().getId(), null);
        }
        throw BizException.param("targetStatus", "目标状态仅支持 COMPLETED、PARTIAL、LEAVE");
    }

    /** 历史遗留资格：待上课、未暂停待排、课次日期严格早于上月第一天。 */
    private void assertLegacyBackfillEligible(Lesson lesson) {
        if (lesson == null || !LessonStatus.PENDING.getCode().equals(lesson.getStatus())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅待上课课次可执行历史遗留补录，请刷新后重试");
        }
        if (Boolean.TRUE.equals(lesson.getPausedPending())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "暂停待排课次不可补录，请先恢复学生");
        }
        LocalDate cutoff = legacyCutoff(DateTimeUtil.today());
        if (lesson.getLessonDate() == null || !lesson.getLessonDate().isBefore(cutoff)) {
            throw BizException.of(ErrorCode.LESSON_TIME_RANGE,
                    "仅早于上月的待上课课次可走历史遗留补录（本月、上月与未来日期请使用原有入口）");
        }
    }

    /** 上月第一天：严格早于该日期才算历史遗留。 */
    public static LocalDate legacyCutoff(LocalDate today) {
        return YearMonth.from(today).minusMonths(1).atDay(1);
    }

    // ------------------------------------------------------------------ 5.3 后台纠错

    /**
     * 后台纠错（api-contract.md §7.4 / backend-design §4.4）：仅允许 已完成/部分上课 ↔ 请假，无日期范围限制；
     * 其余组合 42207；PARTIAL→LEAVE 折价已入账/已转未挂账 42208；LEAVE→完成/部分 顺延待排已补/已撤销 42209。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO correct(Long teacherId, SourceClient source, Long lessonId, LessonCorrectRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        if (req == null || !hasText(req.targetStatus())) {
            throw BizException.param("targetStatus", "目标状态不能为空");
        }
        String target = req.targetStatus().trim();
        boolean toLeave = LessonStatus.LEAVE.getCode().equals(target);
        boolean toCompleted = LessonStatus.COMPLETED.getCode().equals(target);
        boolean toPartial = LessonStatus.PARTIAL.getCode().equals(target);
        if (!toLeave && !toCompleted && !toPartial) {
            throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED);
        }
        if (toPartial && req.actualMinutes() == null) {
            throw BizException.param("actualMinutes", "改判部分上课时实上时长不能为空");
        }
        transitionRules.assertCorrectionAllowed(lesson, target, req.actualMinutes());
        OpMeta meta = req.toMeta();
        if (toLeave) {
            String reasonType = dictService.requireAttendanceReasonType(req.reasonType());
            String reasonDetail = dictService.requireAttendanceReasonDetail(req.reasonDetail());
            meta = new OpMeta(meta.remark(), meta.attachmentIds(), reasonType, reasonDetail, null);
        }
        LessonNoteCommand note = req.note() == null ? null : req.note().toCommand();

        if (toPartial) {
            Integer actualMinutes = req.actualMinutes();
            if (actualMinutes == null) {
                throw BizException.param("actualMinutes", "改判部分上课时实上时长不能为空");
            }
            transitionRules.validateActualMinutes(lesson, actualMinutes);
            LessonStateService.CorrectResult result =
                    lessonStateService.correctToPartial(lesson, source, meta, actualMinutes, note);
            return new LessonActionVO(detail(teacherId, lessonId), null, result.cancelledDeferredLesson().getId());
        }
        if (toCompleted) {
            LessonStateService.CorrectResult result =
                    lessonStateService.correctToCompleted(lesson, source, meta, note);
            return new LessonActionVO(detail(teacherId, lessonId), null, result.cancelledDeferredLesson().getId());
        }
        LessonStateService.CorrectResult result = lessonStateService.correctToLeave(lesson, source, meta, note);
        return new LessonActionVO(detail(teacherId, lessonId), result.deferredLesson().getId(), null);
    }

    /**
     * 实上时长纠错：仅允许 COMPLETED ↔ PARTIAL 及 PARTIAL 调整实上时长，不改请假、不生成或撤销顺延子记录。
     * 已入账或已转未挂账的 PARTIAL 折价拒绝修改（42208）；其余不合法来源或目标返回 42207。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonActionVO correctActual(Long teacherId, SourceClient source, Long lessonId, LessonCorrectRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        if (req == null || !hasText(req.targetStatus())) {
            throw BizException.param("targetStatus", "目标状态不能为空");
        }
        String target = req.targetStatus().trim();
        transitionRules.assertActualCorrectionAllowed(lesson, target, req.actualMinutes());
        OpMeta meta = req.toMeta();
        LessonNoteCommand note = req.note() == null ? null : req.note().toCommand();
        lessonStateService.correctActual(lesson, source, meta, target, req.actualMinutes(), note);
        return new LessonActionVO(detail(teacherId, lessonId), null, null);
    }

    // ------------------------------------------------------------------ 5.4 课后记录

    /**
     * 补录课后记录（api-contract.md §7.5.1）：至少一项非空（否则 40001）；课次须 COMPLETED/PARTIAL（否则 42201）；
     * 已有记录 → 40903。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonNoteVO createNote(Long teacherId, Long lessonId, LessonNoteRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        if (req == null || req.toCommand().isBlank()) {
            throw BizException.param("content", "内容、作业、反馈至少填写一项");
        }
        assertNoteStatus(lesson);
        if (findNote(lessonId) != null) {
            throw BizException.of(ErrorCode.NOTE_EXISTS);
        }
        LessonNote note = new LessonNote();
        note.setLessonId(lessonId);
        note.setContent(emptyIfNull(req.content()));
        note.setHomework(emptyIfNull(req.homework()));
        note.setFeedback(emptyIfNull(req.feedback()));
        try {
            lessonNoteMapper.insert(note);
        } catch (DuplicateKeyException ex) {
            throw BizException.of(ErrorCode.NOTE_EXISTS);
        }
        return toNoteVO(findNote(lessonId));
    }

    /**
     * 修改课后记录（api-contract.md §7.5.2）：记录不存在 → 40401；课次须 COMPLETED/PARTIAL（否则 42201）；
     * 全量覆盖三项（未传按空串）。
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonNoteVO updateNote(Long teacherId, Long lessonId, LessonNoteRequest req) {
        teacherWriteLock.lock(teacherId);
        Lesson lesson = lockOwned(teacherId, lessonId);
        if (req == null || req.toCommand().isBlank()) {
            throw BizException.param("content", "内容、作业、反馈至少填写一项");
        }
        LessonNote existing = findNote(lessonId);
        if (existing == null) {
            throw BizException.notFound("课后记录");
        }
        assertNoteStatus(lesson);
        int rows = lessonNoteMapper.update(null, new LambdaUpdateWrapper<LessonNote>()
                .eq(LessonNote::getId, existing.getId())
                .eq(LessonNote::getLessonId, lessonId)
                .set(LessonNote::getContent, emptyIfNull(req.content()))
                .set(LessonNote::getHomework, emptyIfNull(req.homework()))
                .set(LessonNote::getFeedback, emptyIfNull(req.feedback())));
        if (rows != 1) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课后记录已变化，请刷新后重试");
        }
        return toNoteVO(findNote(lessonId));
    }

    // ------------------------------------------------------------------ 归属与规则校验

    /** 归属校验：课次不存在或非当前教师 → 40401（不区分，避免泄露存在性）。 */
    public Lesson assertOwned(Long teacherId, Long lessonId) {
        Lesson lesson = lessonId == null ? null : lessonMapper.selectOne(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getId, lessonId)
                .eq(Lesson::getTeacherId, teacherId));
        if (lesson == null) {
            throw BizException.notFound("课次");
        }
        return lesson;
    }

    /** 写链路锁内重新读取课次（必须先持有教师锁），避免使用查询前的旧状态。 */
    private Lesson lockOwned(Long teacherId, Long lessonId) {
        Lesson lesson = lessonId == null ? null : lessonMapper.selectForUpdate(lessonId, teacherId);
        if (lesson == null) {
            throw BizException.notFound("课次");
        }
        return lesson;
    }

    /**
     * 可操作时间范围校验（backend-design §4.3）：
     * 1) 非 PENDING → 42201；2) 暂停待排（paused_pending=1）→ 42201；
     * 3) 日期：本月内且 ≤ 今天 → 允许；上月 → 放行（上月漏点入口）；其余（未来日期、更早月份）→ 42202。
     */
    public void assertOperableNow(Lesson lesson) {
        assertOperableNow(lesson, DateTimeUtil.today());
    }

    /** 与 {@link #assertOperableNow(Lesson)} 同规则，但“今天”由调用方提供（助手按 Clock/运行时间预览）。 */
    public void assertOperableNow(Lesson lesson, LocalDate today) {
        if (lesson == null || !LessonStatus.PENDING.getCode().equals(lesson.getStatus())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅待上课课次可执行该操作");
        }
        if (Boolean.TRUE.equals(lesson.getPausedPending())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "暂停待排课次不可操作，请先恢复学生");
        }
        if (!isOperable(lesson, today)) {
            throw BizException.of(ErrorCode.LESSON_TIME_RANGE,
                    "课次不在可操作时间范围内（仅本月内不晚于今天的待上课课次，或上月漏点课次可操作）");
        }
    }

    /**
     * 是否处于可操作时间范围（仅看日期规则，不含状态/暂停标记）：本月内 ≤ 今天，或上月（上月漏点入口放行）。
     */
    public boolean isOperable(Lesson lesson) {
        return isOperable(lesson, DateTimeUtil.today());
    }

    /** 与 {@link #isOperable(Lesson)} 同规则，但“今天”由调用方提供。 */
    public boolean isOperable(Lesson lesson, LocalDate today) {
        if (lesson == null || lesson.getLessonDate() == null) {
            return false;
        }
        LocalDate date = lesson.getLessonDate();
        YearMonth current = YearMonth.from(today);
        YearMonth month = YearMonth.from(date);
        return (month.equals(current) && !date.isAfter(today)) || month.equals(current.minusMonths(1));
    }

    private void assertNoteStatus(Lesson lesson) {
        transitionRules.assertNoteWritable(lesson);
    }

    private void validateActualMinutes(int actualMinutes, Integer plannedMinutes) {
        int planned = plannedMinutes == null ? 0 : plannedMinutes;
        if (planned <= 0) {
            throw BizException.param("actualMinutes", "计划时长非法，无法计算少上时长");
        }
        if (actualMinutes < 1 || actualMinutes >= planned) {
            throw BizException.param("actualMinutes",
                    "实上时长须大于等于 1 且小于计划时长 " + planned + " 分钟");
        }
    }

    // ------------------------------------------------------------------ 内部工具

    private LessonListRow selectRow(Long teacherId, Long lessonId) {
        LessonListQuery query = new LessonListQuery();
        query.setTeacherId(teacherId);
        query.setLessonId(lessonId);
        List<LessonListRow> rows = lessonMapper.selectRows(query);
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private LessonNote findNote(Long lessonId) {
        return lessonNoteMapper.selectOne(new LambdaQueryWrapper<LessonNote>()
                .eq(LessonNote::getLessonId, lessonId));
    }

    private static LocalDate parseDate(String text, String field) {
        if (!hasText(text)) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim(), STRICT_DATE);
        } catch (DateTimeParseException ex) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, field + " 日期格式非法，须为 YYYY-MM-DD");
        }
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }

    private static String emptyIfNull(String text) {
        return text == null ? "" : text;
    }

    public static LessonListItemVO toListItem(LessonListRow r) {
        boolean paused = Boolean.TRUE.equals(r.getPausedPending());
        String status = r.getStatus();
        boolean isMakeup = LessonOriginType.MAKEUP.getCode().equals(r.getOriginType());
        return new LessonListItemVO(
                r.getId(),
                r.getStudentId(),
                r.getStudentName(),
                r.getSubjectId(),
                r.getSubjectName(),
                r.getCourseId(),
                r.getLessonDate(),
                r.getSlotId(),
                r.getSlotName(),
                r.getSlotStart(),
                r.getSlotEnd(),
                r.getPlannedMinutes(),
                r.getActualMinutes(),
                r.getShortMinutes() == null ? 0 : r.getShortMinutes(),
                status,
                LessonStatusView.labelOf(status, paused),
                paused,
                r.getOriginType(),
                LessonOriginType.labelOf(r.getOriginType()),
                isMakeup,
                r.getOriginLessonId(),
                r.getOriginLessonDate(),
                r.getDeferredFromDate(),
                r.getBillId(),
                r.getBillMonth(),
                r.getDeductionState(),
                DeductionState.labelOf(r.getDeductionState()),
                r.getDeductionAmount() == null ? 0 : r.getDeductionAmount(),
                r.getRemark() == null ? "" : r.getRemark(),
                Boolean.TRUE.equals(r.getHasNote()),
                r.getCreatedAt(),
                r.getUpdatedAt());
    }

    private static LessonNoteVO toNoteVO(LessonNote note) {
        return new LessonNoteVO(
                note.getLessonId(),
                note.getContent() == null ? "" : note.getContent(),
                note.getHomework() == null ? "" : note.getHomework(),
                note.getFeedback() == null ? "" : note.getFeedback(),
                note.getCreatedAt(),
                note.getUpdatedAt());
    }
}
