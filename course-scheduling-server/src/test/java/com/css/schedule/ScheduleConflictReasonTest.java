package com.css.schedule;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.enums.SourceClient;
import com.css.common.web.ErrorCode;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.lesson.entity.Lesson;
import com.css.schedule.dto.ScheduleChangeRequest;
import com.css.schedule.dto.ScheduleSaveRequest;
import com.css.schedule.service.ScheduleService;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排课冲突原因与事务回滚补测（backend-design §5.3 / api-contract §8.2）。
 *
 * <p>覆盖既有 {@code ScheduleApiTest} 未触达的分支：学生不可用、时段不存在、学科不一致、
 * 课次不可移动/只读、重复提交、无变化变更、顺延补课各冲突原因与 deferredSummary 映射，
 * 以及保存后出账失败（缺单价 42210）时整单回滚。</p>
 */
class ScheduleConflictReasonTest extends ScheduleTestSupport {

    @Autowired private ScheduleService scheduleService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private OperationLogMapper operationLogMapper;

    private Teacher teacher;
    private Subject chinese;
    private Slot morning;
    private Slot noon;
    private LocalDate today;
    private YearMonth current;
    private YearMonth next;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("冲突分支老师");
        chinese = chineseSubject();
        today = DateTimeUtil.today();
        current = YearMonth.from(today);
        next = current.plusMonths(1);
        morning = createSlot(teacher.getId(), "上午", java.time.LocalTime.of(9, 0), java.time.LocalTime.of(11, 0), 1);
        noon = createSlot(teacher.getId(), "午间", java.time.LocalTime.of(11, 0), java.time.LocalTime.of(13, 0), 2);
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(String name, Subject subject, int unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), subject.getId());
        createPrice(student.getId(), subject.getId(), unitPrice);
        return new Enrolled(student, course);
    }

    private JsonNode saveOk(List<Map<String, Object>> changes) throws Exception {
        MvcResult result = save(teacher.getId(), chinese.getId(), MonthUtil.format(next), changes);
        assertOk(result);
        return dataOf(result);
    }

    private JsonNode conflictOf(JsonNode conflicts, String clientId) {
        for (JsonNode conflict : conflicts) {
            if (clientId.equals(conflict.path("clientId").asText())) {
                return conflict;
            }
        }
        throw new AssertionError("未找到 clientId=" + clientId + " 的冲突: " + conflicts);
    }

    private void assertConflict(JsonNode conflicts, String clientId, String reason, String label) {
        JsonNode conflict = conflictOf(conflicts, clientId);
        assertEquals(reason, conflict.path("reason").asText());
        assertEquals(label, conflict.path("reasonLabel").asText());
    }

    private Lesson deferredOrigin(long studentId, long courseId, String belongMonth) {
        return newLesson(teacher.getId(), studentId, courseId, null, null, "DEFERRED_PENDING", null, belongMonth);
    }

    // ================================================================== ADD 冲突

    @Test
    void addConflictsForUnavailableStudentAndForeignSlotWhileOtherChangeSaves() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Student paused = createStudent("暂停生", "PAUSED");
        createCourse(teacher.getId(), paused.getId(), chinese.getId());
        createPrice(paused.getId(), chinese.getId(), 20000);
        Teacher other = createTeacher("其他老师");
        Slot foreignSlot = createSlot(other.getId(), "他人时段",
                java.time.LocalTime.of(14, 0), java.time.LocalTime.of(16, 0), 1);
        LocalDate date = next.atDay(10);

        JsonNode data = saveOk(List.of(
                addChange("c1", paused.getId(), date, morning.getId()),
                addChange("c2", a.student().getId(), date, noon.getId()),
                addChange("c3", a.student().getId(), date.plusDays(1), foreignSlot.getId())));

        assertEquals(1, data.path("saved").size(), "仅合法的 c2 应保存");
        assertEquals("c2", data.path("saved").get(0).path("clientId").asText());
        long savedLessonId = data.path("saved").get(0).path("lessonId").asLong();
        Lesson saved = reload(savedLessonId);
        assertNotNull(saved);
        assertEquals(a.student().getId(), saved.getStudentId());
        assertEquals(noon.getId(), saved.getSlotId());
        assertEquals("PENDING", saved.getStatus());

        JsonNode conflicts = data.path("conflicts");
        assertEquals(2, conflicts.size());
        assertConflict(conflicts, "c1", "STUDENT_NOT_AVAILABLE", "学生非在读或无该学科在读课程");
        JsonNode c1 = conflictOf(conflicts, "c1");
        assertEquals(paused.getId(), c1.path("studentId").asLong());
        assertEquals(date.toString(), c1.path("date").asText());
        assertTrue(c1.path("lessonId").isNull(), "未落库的 ADD 冲突无 lessonId");
        assertConflict(conflicts, "c3", "SLOT_NOT_FOUND", "时段模板不存在");
        assertEquals(foreignSlot.getId(), conflictOf(conflicts, "c3").path("slotId").asLong());

        assertEquals(1, lessonCountOf(teacher.getId()), "不可用学生/他人时段均不得生成课次");
    }

    @Test
    void moveRejectsSubjectMismatchWhenSourceLessonBelongsToAnotherSubject() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Subject math = createSubject("数学", 2);
        Course mathCourse = createCourse(teacher.getId(), a.student().getId(), math.getId());
        createPrice(a.student().getId(), math.getId(), 18000);
        Lesson mathLesson = newLesson(teacher.getId(), a.student().getId(), mathCourse.getId(),
                next.atDay(6), morning, "PENDING");

        JsonNode data = saveOk(List.of(
                moveChange("c1", mathLesson.getId(), next.atDay(7), noon.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c1", "SUBJECT_MISMATCH", "学科与当前排课学科不一致");
        assertEquals(mathLesson.getId(), conflictOf(conflicts, "c1").path("lessonId").asLong());
        Lesson unchanged = reload(mathLesson.getId());
        assertEquals("PENDING", unchanged.getStatus());
        assertEquals(next.atDay(6), unchanged.getLessonDate());
        assertEquals(morning.getId(), unchanged.getSlotId());
    }

    @Test
    void moveRejectsCompletedAndPausedPendingLessonsAsNotMovable() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson completed = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                next.atDay(5), morning, "COMPLETED");
        Lesson paused = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                next.atDay(6), morning, "PENDING");
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);

        JsonNode data = saveOk(List.of(
                moveChange("c1", completed.getId(), next.atDay(7), noon.getId()),
                moveChange("c2", paused.getId(), next.atDay(8), noon.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(2, conflicts.size());
        assertConflict(conflicts, "c1", "LESSON_NOT_MOVABLE", "课次当前状态不允许该操作");
        assertConflict(conflicts, "c2", "LESSON_NOT_MOVABLE", "课次当前状态不允许该操作");
        assertEquals("COMPLETED", reload(completed.getId()).getStatus());
        Lesson pausedAfter = reload(paused.getId());
        assertEquals("PENDING", pausedAfter.getStatus());
        assertTrue(pausedAfter.getPausedPending());
        assertEquals(next.atDay(6), pausedAfter.getLessonDate());
    }

    @Test
    void moveRejectsSourceLessonInPastDateOfCurrentMonthAsReadOnly() throws Exception {
        Assumptions.assumeTrue(DateTimeUtil.today().getDayOfMonth() > 1,
                "当月 1 日不存在已过日期，无法构造当月只读源课次");
        Enrolled a = enroll("张三", chinese, 20000);
        // 源课次在当月已过日期（请求月份=当月，目标日期=今天）：源日期只读 → LESSON_DATE_READONLY
        Lesson pastLesson = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                current.atDay(1), morning, "PENDING");
        LocalDate targetDate = DateTimeUtil.today();

        MvcResult result = save(teacher.getId(), chinese.getId(), MonthUtil.format(current),
                List.of(moveChange("c1", pastLesson.getId(), targetDate, noon.getId())));
        assertOk(result);
        JsonNode data = dataOf(result);

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c1", "LESSON_DATE_READONLY", "课次所在日期只读");
        Lesson unchanged = reload(pastLesson.getId());
        assertEquals("PENDING", unchanged.getStatus());
        assertEquals(current.atDay(1), unchanged.getLessonDate());
        assertEquals(morning.getId(), unchanged.getSlotId());
    }

    @Test
    void moveRejectsDuplicateLessonChangeAndKeepsFirstResult() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson source = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                next.atDay(5), morning, "PENDING");

        JsonNode data = saveOk(List.of(
                moveChange("c1", source.getId(), next.atDay(6), noon.getId()),
                moveChange("c2", source.getId(), next.atDay(7), morning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size(), "首次变更成功，第二次同源课次变更应判重复");
        assertEquals("c1", saved.get(0).path("clientId").asText());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c2", "DUPLICATE_CHANGE", "同一目标重复提交");
        assertEquals(source.getId(), conflictOf(conflicts, "c2").path("lessonId").asLong());

        Lesson archived = reload(source.getId());
        assertEquals("RESCHEDULED", archived.getStatus());
        Lesson created = reload(saved.get(0).path("newLessonId").asLong());
        assertEquals(next.atDay(6), created.getLessonDate());
        assertEquals(noon.getId(), created.getSlotId());
        assertEquals("PENDING", created.getStatus());
        assertEquals(0, lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacher.getId())
                .eq(Lesson::getLessonDate, next.atDay(7))).intValue(), "重复变更不得另建课次");
    }

    @Test
    void moveToSameDateAndSlotIsRejectedAsInvalidChange() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson source = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                next.atDay(5), morning, "PENDING");

        JsonNode data = saveOk(List.of(
                moveChange("c1", source.getId(), next.atDay(5), morning.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c1", "INVALID_CHANGE", "变更字段缺失或非法");
        Lesson unchanged = reload(source.getId());
        assertEquals("PENDING", unchanged.getStatus());
        assertEquals(next.atDay(5), unchanged.getLessonDate());
        assertEquals(morning.getId(), unchanged.getSlotId());
    }

    // ================================================================== DEFER_MAKEUP 冲突

    @Test
    void deferMakeupReportsSubjectMismatchAndUnavailableStudentInSummary() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Subject math = createSubject("数学", 2);
        Course mathCourse = createCourse(teacher.getId(), a.student().getId(), math.getId());
        createPrice(a.student().getId(), math.getId(), 18000);
        Lesson mathOrigin = deferredOrigin(a.student().getId(), mathCourse.getId(),
                MonthUtil.format(current.minusMonths(1)));

        Student paused = createStudent("暂停生", "PAUSED");
        Course pausedCourse = createCourse(teacher.getId(), paused.getId(), chinese.getId());
        createPrice(paused.getId(), chinese.getId(), 20000);
        Lesson pausedOrigin = deferredOrigin(paused.getId(), pausedCourse.getId(),
                MonthUtil.format(current.minusMonths(2)));

        LocalDate date = next.atDay(12);
        JsonNode data = saveOk(List.of(
                deferMakeupChange("c1", mathOrigin.getId(), date, morning.getId()),
                deferMakeupChange("c2", pausedOrigin.getId(), date, noon.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(2, conflicts.size());
        assertConflict(conflicts, "c1", "SUBJECT_MISMATCH", "学科与当前排课学科不一致");
        assertConflict(conflicts, "c2", "STUDENT_NOT_AVAILABLE", "学生非在读或无该学科在读课程");

        JsonNode summary = data.path("deferredSummary");
        assertEquals(2, summary.path("totalCount").asInt());
        assertEquals(0, summary.path("placedCount").asInt());
        assertEquals(2, summary.path("leftCount").asInt());
        Map<Long, JsonNode> items = new HashMap<>();
        for (JsonNode item : summary.path("items")) {
            items.put(item.path("originLessonId").asLong(), item);
        }
        assertEquals("CONFLICT", items.get(mathOrigin.getId()).path("outcome").asText());
        assertEquals("SUBJECT_MISMATCH", items.get(mathOrigin.getId()).path("reason").asText());
        assertEquals("学科与当前排课学科不一致", items.get(mathOrigin.getId()).path("reasonLabel").asText());
        assertEquals("CONFLICT", items.get(pausedOrigin.getId()).path("outcome").asText());
        assertEquals("STUDENT_NOT_AVAILABLE", items.get(pausedOrigin.getId()).path("reason").asText());

        assertEquals("DEFERRED_PENDING", reload(mathOrigin.getId()).getStatus());
        assertEquals("DEFERRED_PENDING", reload(pausedOrigin.getId()).getStatus());
        assertNull(reload(mathOrigin.getId()).getLessonDate());
        assertNull(reload(pausedOrigin.getId()).getLessonDate());
    }

    @Test
    void deferMakeupRejectsForeignSlotAsSlotNotFound() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson origin = deferredOrigin(a.student().getId(), a.course().getId(),
                MonthUtil.format(current.minusMonths(1)));
        Teacher other = createTeacher("其他老师");
        Slot foreignSlot = createSlot(other.getId(), "他人时段",
                java.time.LocalTime.of(14, 0), java.time.LocalTime.of(16, 0), 1);

        JsonNode data = saveOk(List.of(
                deferMakeupChange("c1", origin.getId(), next.atDay(9), foreignSlot.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c1", "SLOT_NOT_FOUND", "时段模板不存在");
        assertEquals(origin.getId(), conflictOf(conflicts, "c1").path("originLessonId").asLong());
        assertEquals(foreignSlot.getId(), conflictOf(conflicts, "c1").path("slotId").asLong());

        JsonNode summary = data.path("deferredSummary");
        assertEquals(1, summary.path("totalCount").asInt());
        assertEquals(0, summary.path("placedCount").asInt());
        JsonNode item = summary.path("items").get(0);
        assertEquals("CONFLICT", item.path("outcome").asText());
        assertEquals("SLOT_NOT_FOUND", item.path("reason").asText());
        assertEquals("DEFERRED_PENDING", reload(origin.getId()).getStatus());
    }

    @Test
    void deferMakeupRejectsDuplicateOriginWithinOneRequest() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson origin = deferredOrigin(a.student().getId(), a.course().getId(),
                MonthUtil.format(current.minusMonths(1)));

        JsonNode data = saveOk(List.of(
                deferMakeupChange("c1", origin.getId(), next.atDay(9), morning.getId()),
                deferMakeupChange("c2", origin.getId(), next.atDay(10), noon.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("c1", saved.get(0).path("clientId").asText());
        long newLessonId = saved.get(0).path("lessonId").asLong();
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertConflict(conflicts, "c2", "DUPLICATE_CHANGE", "同一目标重复提交");
        assertEquals(origin.getId(), conflictOf(conflicts, "c2").path("originLessonId").asLong());

        Lesson archived = reload(origin.getId());
        assertEquals("DEFERRED_SCHEDULED", archived.getStatus());
        Lesson created = reload(newLessonId);
        assertEquals("PENDING", created.getStatus());
        assertEquals(next.atDay(9), created.getLessonDate());
        assertEquals(morning.getId(), created.getSlotId());
        assertEquals("MAKEUP", created.getOriginType());
        assertEquals(origin.getId(), created.getOriginLessonId());
        assertEquals(1, data.path("deferredSummary").path("placedCount").asInt());
        assertEquals(0, data.path("deferredSummary").path("leftCount").asInt());
    }

    @Test
    void deferMakeupRejectsMissingAndCrossTeacherOriginAsLessonNotFound() throws Exception {
        Teacher other = createTeacher("其他老师");
        Student otherStudent = createStudent("他生");
        Course otherCourse = createCourse(other.getId(), otherStudent.getId(), chinese.getId());
        createPrice(otherStudent.getId(), chinese.getId(), 20000);
        Lesson otherOrigin = newLesson(other.getId(), otherStudent.getId(), otherCourse.getId(),
                null, null, "DEFERRED_PENDING", null, MonthUtil.format(current.minusMonths(1)));

        JsonNode data = saveOk(List.of(
                deferMakeupChange("c1", 999999L, next.atDay(8), morning.getId()),
                deferMakeupChange("c2", otherOrigin.getId(), next.atDay(9), noon.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(2, conflicts.size());
        assertConflict(conflicts, "c1", "LESSON_NOT_FOUND", "课次不存在");
        assertConflict(conflicts, "c2", "LESSON_NOT_FOUND", "课次不存在");
        assertEquals(999999L, conflictOf(conflicts, "c1").path("originLessonId").asLong());
        assertEquals(otherOrigin.getId(), conflictOf(conflicts, "c2").path("originLessonId").asLong());

        JsonNode summary = data.path("deferredSummary");
        assertEquals(0, summary.path("totalCount").asInt(), "本教师无顺延待排记录");
        assertEquals(0, summary.path("items").size());
        assertEquals("DEFERRED_PENDING", reload(otherOrigin.getId()).getStatus());
    }

    // ================================================================== 请求级校验与事务回滚

    @Test
    void saveRejectsInvalidDateFormatAndMissingRequiredFieldsPerChangeType() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        LocalDate date = next.atDay(5);

        Map<String, Object> badAddDate = addChange("c1", a.student().getId(), date, morning.getId());
        badAddDate.put("date", "2027/01/01");
        assertCode(40002, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(badAddDate)));

        assertCode(40002, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(map("clientId", "c2", "type", "MOVE", "lessonId", 999L,
                        "toDate", "not-a-date", "toSlotId", morning.getId()))));

        // 各类型缺少必填字段 → 40001
        assertCode(40001, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(map("clientId", "c3", "type", "MOVE", "lessonId", 999L))));
        assertCode(40001, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(map("clientId", "c4", "type", "REMOVE"))));
        assertCode(40001, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(map("clientId", "c5", "type", "UPDATE"))));
        assertCode(40001, save(teacher.getId(), chinese.getId(), MonthUtil.format(next),
                List.of(map("clientId", "c6", "type", "DEFER_MAKEUP", "date", date.toString()))));

        assertEquals(0, lessonCountOf(teacher.getId()), "请求级校验失败不得落库任何课次");
    }

    @Test
    void saveRollsBackAllChangesWhenBillingFailsForMissingPrice() {
        Student priced = createStudent("有价学生");
        createCourse(teacher.getId(), priced.getId(), chinese.getId());
        createPrice(priced.getId(), chinese.getId(), 20000);

        Student noPrice = createStudent("缺价学生");
        createCourse(teacher.getId(), noPrice.getId(), chinese.getId());
        // 故意不写 student_price：保存后出账阶段抛 42210

        LocalDate date = next.atDay(5);
        ScheduleSaveRequest req = new ScheduleSaveRequest(chinese.getId(), MonthUtil.format(next), List.of(
                new ScheduleChangeRequest("c1", "ADD", priced.getId(), date.toString(), morning.getId(),
                        null, null, null, null),
                new ScheduleChangeRequest("c2", "ADD", noPrice.getId(), date.toString(), noon.getId(),
                        null, null, null, null)));

        TransactionTemplate nested = new TransactionTemplate(transactionManager);
        nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        BizException ex = assertThrows(BizException.class,
                () -> nested.executeWithoutResult(status -> scheduleService.save(
                        teacher.getId(), SourceClient.WEB_ADMIN, req)));
        assertEquals(ErrorCode.PRICE_MISSING, ex.getErrorCode());

        // 嵌套事务回滚：先成功新增的课次、收费单与操作记录均不残留
        assertEquals(0, lessonCountOf(teacher.getId()), "出账失败应回滚已新增课次");
        assertEquals(0L, billMapper.selectCount(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacher.getId())
                .eq(Bill::getMonth, MonthUtil.format(next))));
        assertEquals(0L, operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getTeacherId, teacher.getId())));
        Set<Long> studentIds = new HashSet<>(List.of(priced.getId(), noPrice.getId()));
        assertTrue(studentIds.stream().allMatch(id -> studentMapper.selectById(id) != null),
                "学生档案本身不受排课回滚影响");
    }
}
