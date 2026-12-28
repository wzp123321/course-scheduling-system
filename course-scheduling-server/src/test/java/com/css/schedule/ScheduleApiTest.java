package com.css.schedule;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排课接口集成测试（tasks 6.1–6.3 / api-contract §8.1–8.2 / backend-design §5.3）。
 * <p>覆盖网格数据与可编辑范围、请求级校验、同格/跨学科重叠拦截、部分成功、顺延补课、调课/取消/改学生、
 * 已计费约束以及保存后触发收费单生成。每个测试方法在事务内执行并回滚，独立造数避免类间污染。</p>
 */
class ScheduleApiTest extends ScheduleTestSupport {

    private Teacher teacher;
    private Subject chinese;
    private Slot morning;
    private Slot lateMorning;
    private Slot noon;
    private LocalDate today;
    private YearMonth current;
    private YearMonth next;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("排课测试老师");
        chinese = chineseSubject();
        today = DateTimeUtil.today();
        current = YearMonth.from(today);
        next = current.plusMonths(1);
        // 三个互相重叠的时段，用于同格与时间区间校验
        morning = createSlot(teacher.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        lateMorning = createSlot(teacher.getId(), "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0), 2);
        noon = createSlot(teacher.getId(), "午间", LocalTime.of(11, 0), LocalTime.of(13, 0), 3);
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(String name, Subject subject, int unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), subject.getId());
        createPrice(student.getId(), subject.getId(), unitPrice);
        return new Enrolled(student, course);
    }

    private Course addSubject(Student student, Subject subject, int unitPrice) {
        Course course = createCourse(teacher.getId(), student.getId(), subject.getId());
        createPrice(student.getId(), subject.getId(), unitPrice);
        return course;
    }

    private JsonNode grid(Subject subject, YearMonth month) throws Exception {
        MvcResult result = getReq(teacher.getId(), "/api/schedule",
                "subjectId", String.valueOf(subject.getId()), "month", MonthUtil.format(month));
        assertOk(result);
        return dataOf(result);
    }

    private MvcResult postSave(Object body) throws Exception {
        return postReq(teacher.getId(), "/api/schedule/save", objectMapper.writeValueAsString(body));
    }

    private JsonNode saveOk(YearMonth month, List<Map<String, Object>> changes) throws Exception {
        MvcResult result = save(teacher.getId(), chinese.getId(), MonthUtil.format(month), changes);
        assertOk(result);
        return dataOf(result);
    }

    private Lesson deferredOrigin(Enrolled enrolled, String belongMonth, Long billId) {
        return newLesson(teacher.getId(), enrolled.student().getId(), enrolled.course().getId(),
                null, null, "DEFERRED_PENDING", billId, belongMonth);
    }

    /** 取网格中某日某时段的课次节点；无课次时返回的节点 isNull() 为 true。 */
    private JsonNode cellLesson(JsonNode grid, LocalDate date, long slotId) {
        for (JsonNode day : grid.path("days")) {
            if (!date.toString().equals(day.path("date").asText())) {
                continue;
            }
            for (JsonNode cell : day.path("cells")) {
                if (cell.path("slotId").asLong() == slotId) {
                    return cell.path("lesson");
                }
            }
        }
        throw new AssertionError("网格中未找到 " + date + " / slot " + slotId + " 的格子");
    }

    // ================================================================== 6.1 网格

    @Test
    void gridReturnsMonthDaysSlotsStudentsAndCrossSubjectCells() throws Exception {
        LocalDate date = next.atDay(12);
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 15000);
        Subject math = createSubject("数学", 2);
        Enrolled c = enroll("王五", math, 18000);

        // 暂停学生不进入学生池（student.status 非 ACTIVE）
        Student paused = createStudent("赵六", "PAUSED");
        createCourse(teacher.getId(), paused.getId(), chinese.getId());
        createPrice(paused.getId(), chinese.getId(), 12000);
        // 课程非 ACTIVE 的学生不进入学生池
        Enrolled closed = enroll("周八", chinese, 13000);
        closed.course().setStatus("CLOSED");
        courseMapper.updateById(closed.course());

        Lesson mathLesson = newLesson(teacher.getId(), c.student().getId(), c.course().getId(),
                date, morning, "PENDING");
        Lesson chineseLesson = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, lateMorning, "COMPLETED");
        Lesson deferred1 = deferredOrigin(a, MonthUtil.format(current.minusMonths(1)), null);
        Lesson deferred2 = deferredOrigin(c, MonthUtil.format(current.minusMonths(2)), null);

        JsonNode data = grid(chinese, next);

        assertEquals(MonthUtil.format(next), data.path("month").asText());
        assertEquals(today.toString(), data.path("today").asText());
        assertTrue(data.path("editable").asBoolean());
        assertEquals(next.atDay(1).toString(), data.path("editableFromDate").asText());
        assertEquals(next.atEndOfMonth().toString(), data.path("editableToDate").asText());
        assertEquals(chinese.getId(), data.path("subject").path("id").asLong());
        assertEquals("语文", data.path("subject").path("name").asText());

        JsonNode slots = data.path("slots");
        assertEquals(3, slots.size(), "网格列应为当前教师全部时段模板（按 sortOrder 升序）");
        assertEquals(morning.getId(), slots.get(0).path("id").asLong());
        assertEquals(lateMorning.getId(), slots.get(1).path("id").asLong());
        assertEquals(noon.getId(), slots.get(2).path("id").asLong());

        JsonNode days = data.path("days");
        assertEquals(next.lengthOfMonth(), days.size(), "网格行应为整月每天");
        for (int i = 0; i < days.size(); i++) {
            LocalDate dayDate = next.atDay(i + 1);
            JsonNode day = days.get(i);
            assertEquals(dayDate.toString(), day.path("date").asText());
            assertEquals(i + 1, day.path("day").asInt());
            assertEquals(dayDate.getDayOfWeek().getValue(), day.path("weekday").asInt());
            assertTrue(day.path("editable").asBoolean(), "下月每天均可编辑");
            JsonNode cells = day.path("cells");
            assertEquals(slots.size(), cells.size(), "cells 应与 slots 一一对应");
            for (int j = 0; j < cells.size(); j++) {
                assertEquals(slots.get(j).path("id").asLong(), cells.get(j).path("slotId").asLong());
            }
        }

        // 格内课次不分学科：数学课次也出现在语文视图的同一格
        JsonNode mathNode = cellLesson(data, date, morning.getId());
        assertFalse(mathNode.isNull());
        assertEquals(mathLesson.getId(), mathNode.path("id").asLong());
        assertEquals(c.student().getId(), mathNode.path("studentId").asLong());
        assertEquals("王五", mathNode.path("studentName").asText());
        assertEquals(math.getId(), mathNode.path("subjectId").asLong());
        assertEquals("数学", mathNode.path("subjectName").asText());
        assertEquals("PENDING", mathNode.path("status").asText());
        assertEquals("09:00", mathNode.path("slotStart").asText());
        assertEquals("11:00", mathNode.path("slotEnd").asText());

        JsonNode chineseNode = cellLesson(data, date, lateMorning.getId());
        assertEquals(chineseLesson.getId(), chineseNode.path("id").asLong());
        assertEquals("COMPLETED", chineseNode.path("status").asText());
        assertTrue(cellLesson(data, date, noon.getId()).isNull(), "无课次的格子 lesson 为 null");

        // 学生池：仅当前教师该学科 ACTIVE 课程 + ACTIVE 学生，按 id 升序，带当前单价
        JsonNode students = data.path("students");
        assertEquals(2, students.size());
        assertEquals(a.student().getId(), students.get(0).path("id").asLong());
        assertEquals("张三", students.get(0).path("name").asText());
        assertEquals("SENIOR_1", students.get(0).path("gradeCode").asText());
        assertEquals("高一", students.get(0).path("gradeLabel").asText());
        assertEquals(20000, students.get(0).path("unitPrice").asInt());
        assertEquals(b.student().getId(), students.get(1).path("id").asLong());
        assertEquals(15000, students.get(1).path("unitPrice").asInt());

        // 顺延待补区：不分学科、按 id 升序、sourceMonth=belongMonth
        JsonNode deferred = data.path("deferred");
        assertEquals(2, deferred.size());
        assertEquals(2, data.path("deferredTotal").asInt());
        assertEquals(deferred1.getId(), deferred.get(0).path("originLessonId").asLong());
        assertEquals(a.student().getId(), deferred.get(0).path("studentId").asLong());
        assertEquals("张三", deferred.get(0).path("studentName").asText());
        assertEquals("语文", deferred.get(0).path("subjectName").asText());
        assertEquals(MonthUtil.format(current.minusMonths(1)), deferred.get(0).path("sourceMonth").asText());
        assertEquals("晚辅", deferred.get(0).path("slotName").asText());
        assertEquals(120, deferred.get(0).path("plannedMinutes").asInt());
        assertEquals(deferred2.getId(), deferred.get(1).path("originLessonId").asLong());
        assertEquals("王五", deferred.get(1).path("studentName").asText());
        assertEquals("数学", deferred.get(1).path("subjectName").asText());
        assertEquals(MonthUtil.format(current.minusMonths(2)), deferred.get(1).path("sourceMonth").asText());
    }

    @Test
    void gridEditableRangeCoversCurrentAndNextMonthOnly() throws Exception {
        JsonNode currentGrid = grid(chinese, current);
        assertTrue(currentGrid.path("editable").asBoolean(), "当月整月可编辑");
        assertEquals(today.toString(), currentGrid.path("editableFromDate").asText());
        assertEquals(current.atEndOfMonth().toString(), currentGrid.path("editableToDate").asText());
        JsonNode currentDays = currentGrid.path("days");
        assertEquals(current.lengthOfMonth(), currentDays.size());
        for (int i = 0; i < currentDays.size(); i++) {
            LocalDate date = current.atDay(i + 1);
            boolean expected = !date.isBefore(today);
            assertEquals(expected, currentDays.get(i).path("editable").asBoolean(),
                    "当月日期 " + date + " 的可编辑性（已过日期只读）");
        }

        JsonNode nextGrid = grid(chinese, next);
        assertTrue(nextGrid.path("editable").asBoolean(), "下月整月可编辑");
        assertEquals(next.atDay(1).toString(), nextGrid.path("editableFromDate").asText());
        assertEquals(next.atEndOfMonth().toString(), nextGrid.path("editableToDate").asText());
        for (JsonNode day : nextGrid.path("days")) {
            assertTrue(day.path("editable").asBoolean(), "下月每天可编辑: " + day.path("date").asText());
        }

        for (YearMonth readOnly : List.of(current.minusMonths(1), current.plusMonths(2))) {
            JsonNode readOnlyGrid = grid(chinese, readOnly);
            assertFalse(readOnlyGrid.path("editable").asBoolean(), "更早/更晚月份整月只读: " + readOnly);
            assertTrue(readOnlyGrid.path("editableFromDate").isNull(), "不可编辑月 editableFromDate 为 null");
            assertTrue(readOnlyGrid.path("editableToDate").isNull(), "不可编辑月 editableToDate 为 null");
            for (JsonNode day : readOnlyGrid.path("days")) {
                assertFalse(day.path("editable").asBoolean(),
                        "不可编辑月每天只读: " + readOnly + " " + day.path("date").asText());
            }
        }
    }

    @Test
    void gridRejectsInvalidSubjectAndMonth() throws Exception {
        // 缺少必填查询参数
        assertCode(40001, getReq(teacher.getId(), "/api/schedule", "month", MonthUtil.format(next)));
        assertCode(40001, getReq(teacher.getId(), "/api/schedule",
                "subjectId", String.valueOf(chinese.getId())));
        // 月份格式非法
        assertCode(40002, getReq(teacher.getId(), "/api/schedule",
                "subjectId", String.valueOf(chinese.getId()), "month", "2027-13"));
        // 学科不存在
        assertCode(40401, getReq(teacher.getId(), "/api/schedule",
                "subjectId", "999999", "month", MonthUtil.format(next)));
        // 学科已停用
        Subject disabled = createSubject("停用学科", 9, false);
        assertCode(42201, getReq(teacher.getId(), "/api/schedule",
                "subjectId", String.valueOf(disabled.getId()), "month", MonthUtil.format(next)));
    }

    // ================================================================== 6.1 保存请求级校验

    @Test
    void saveRejectsRequestLevelInvalidInputWithoutPersisting() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        String month = MonthUtil.format(next);
        LocalDate date = next.atDay(5);
        long studentId = a.student().getId();

        // changes 缺失 / null
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month)));
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month, "changes", null)));
        // clientId 重复
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month, "changes", List.of(
                addChange("dup", studentId, date, morning.getId()),
                addChange("dup", studentId, date, lateMorning.getId())))));
        // ADD 缺必填字段
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month, "changes", List.of(
                map("clientId", "c1", "type", "ADD", "studentId", studentId,
                        "slotId", morning.getId())))));
        // 非法变更类型
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month, "changes", List.of(
                map("clientId", "c1", "type", "UNKNOWN", "studentId", studentId,
                        "date", date.toString(), "slotId", morning.getId())))));
        // 月份格式非法
        assertCode(40002, postSave(map("subjectId", chinese.getId(), "month", "2027-13", "changes", List.of())));
        // 月份超出可编辑范围（只能是当月或下月）
        assertCode(42203, postSave(map("subjectId", chinese.getId(),
                "month", MonthUtil.format(next.plusMonths(1)), "changes", List.of())));
        // 变更目标日期不落在请求月份内
        assertCode(40001, postSave(map("subjectId", chinese.getId(), "month", month, "changes", List.of(
                addChange("c1", studentId, next.plusMonths(1).atDay(3), morning.getId())))));
        // 学科不存在
        assertCode(40401, postSave(map("subjectId", 999999L, "month", month, "changes", List.of())));
        // 学科已停用
        Subject disabled = createSubject("停用学科", 9, false);
        assertCode(42201, postSave(map("subjectId", disabled.getId(), "month", month, "changes", List.of())));

        assertEquals(0, lessonCountOf(teacher.getId()), "请求级校验失败不得落库任何课次");
    }

    @Test
    void saveRejectsPastDateInCurrentMonth() throws Exception {
        Assumptions.assumeTrue(today.getDayOfMonth() > 1, "当月 1 日不存在已过日期，跳过该断言");
        Enrolled a = enroll("张三", chinese, 20000);
        MvcResult result = save(teacher.getId(), chinese.getId(), MonthUtil.format(current),
                List.of(addChange("c1", a.student().getId(), current.atDay(1), morning.getId())));
        assertCode(42203, result);
        assertEquals(0, lessonCountOf(teacher.getId()));
    }

    @Test
    void saveRequiresSourceClientHeader() throws Exception {
        String json = objectMapper.writeValueAsString(map("subjectId", chinese.getId(),
                "month", MonthUtil.format(next), "changes", List.of()));
        assertCode(40003, postWithoutSource(teacher.getId(), "/api/schedule/save", json));
    }

    // ================================================================== 6.1 部分成功与冲突

    @Test
    void savePartiallySucceedsAndReportsCrossSubjectCellConflict() throws Exception {
        LocalDate conflictDate = next.atDay(10);
        LocalDate savedDate = next.atDay(11);
        Enrolled a = enroll("张三", chinese, 20000);
        Subject math = createSubject("数学", 2);
        Enrolled b = enroll("李四", math, 18000);
        // 占用者来自另一学科（数学），证明同格占用跨学科拦截
        Lesson occupant = newLesson(teacher.getId(), b.student().getId(), b.course().getId(),
                conflictDate, morning, "PENDING");

        JsonNode data = saveOk(next, List.of(
                addChange("c1", a.student().getId(), conflictDate, morning.getId()),
                addChange("c2", a.student().getId(), savedDate, lateMorning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size(), "无冲突变更应成功落库");
        assertEquals("c2", saved.get(0).path("clientId").asText());
        assertEquals("ADD", saved.get(0).path("type").asText());
        long newLessonId = saved.get(0).path("lessonId").asLong();
        assertTrue(newLessonId > 0);

        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size(), "冲突变更应逐条返回且不落库");
        JsonNode conflict = conflicts.get(0);
        assertEquals("c1", conflict.path("clientId").asText());
        assertEquals("ADD", conflict.path("type").asText());
        assertEquals("CELL_OCCUPIED", conflict.path("reason").asText());
        assertEquals("该格已有排课", conflict.path("reasonLabel").asText());
        assertEquals(conflictDate.toString(), conflict.path("date").asText());
        assertEquals(morning.getId(), conflict.path("slotId").asLong());
        assertEquals(a.student().getId(), conflict.path("studentId").asLong());
        JsonNode conflictOccupant = conflict.path("occupant");
        assertEquals(occupant.getId(), conflictOccupant.path("lessonId").asLong());
        assertEquals(b.student().getId(), conflictOccupant.path("studentId").asLong());
        assertEquals("李四", conflictOccupant.path("studentName").asText());
        assertEquals(conflictDate.toString(), conflictOccupant.path("lessonDate").asText());
        assertEquals("上午", conflictOccupant.path("slotName").asText());
        assertEquals("09:00", conflictOccupant.path("slotStart").asText());

        // 冲突格未落库，其余变更落库
        Lesson created = reload(newLessonId);
        assertNotNull(created);
        assertEquals(a.student().getId(), created.getStudentId());
        assertEquals(savedDate, created.getLessonDate());
        assertEquals(lateMorning.getId(), created.getSlotId());
        assertEquals("PENDING", created.getStatus());
        assertEquals(occupant.getId(), reload(occupant.getId()).getId());
        assertEquals("PENDING", reload(occupant.getId()).getStatus());
        JsonNode conflictCellLesson = cellLesson(grid(chinese, next), conflictDate, morning.getId());
        assertEquals(occupant.getId(), conflictCellLesson.path("id").asLong(),
                "冲突格应仍为原占用者，不得由本次保存新增课次");
    }

    @Test
    void saveRejectsCrossSubjectStudentTimeOverlapButAllowsAdjacentEndpoint() throws Exception {
        LocalDate date = next.atDay(9);
        Enrolled a = enroll("张三", chinese, 20000);
        Subject math = createSubject("数学", 2);
        Course mathCourse = addSubject(a.student(), math, 18000);
        // 该生同日已有数学课 09:00–11:00，跨学科参与时间区间校验
        Lesson mathLesson = newLesson(teacher.getId(), a.student().getId(), mathCourse.getId(),
                date, morning, "PENDING");

        JsonNode data = saveOk(next, List.of(
                addChange("c1", a.student().getId(), date, lateMorning.getId()),
                addChange("c2", a.student().getId(), date, noon.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size(), "同一学生 11:00–13:00 与 09:00–11:00 端点相邻，不应重叠");
        assertEquals("c2", saved.get(0).path("clientId").asText());

        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("c1", conflict.path("clientId").asText());
        assertEquals("TIME_OVERLAP", conflict.path("reason").asText());
        assertEquals("该学生同日已有时间重叠的课次", conflict.path("reasonLabel").asText());
        assertEquals(mathLesson.getId(), conflict.path("occupant").path("lessonId").asLong());
        assertEquals(a.student().getId(), conflict.path("occupant").path("studentId").asLong());
        assertEquals("09:00", conflict.path("occupant").path("slotStart").asText());
        assertEquals("11:00", conflict.path("occupant").path("slotEnd").asText());

        // 该生只保留原数学课次与端点相邻的语文新增，重叠的语文新增未落库
        assertEquals(2, lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacher.getId())
                .eq(Lesson::getStudentId, a.student().getId())).intValue());
        Lesson adjacent = reload(saved.get(0).path("lessonId").asLong());
        assertEquals(date, adjacent.getLessonDate());
        assertEquals(noon.getId(), adjacent.getSlotId());
        assertEquals(chinese.getId(), courseMapper.selectById(adjacent.getCourseId()).getSubjectId());
    }

    // ================================================================== 6.1 保存即生成收费单

    @Test
    void saveGeneratesBillForEachStudentAndWritesBackBillId() throws Exception {
        LocalDate date = next.atDay(12);
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 15000);

        JsonNode data = saveOk(next, List.of(
                addChange("c1", a.student().getId(), date, morning.getId()),
                addChange("c2", b.student().getId(), date, lateMorning.getId())));

        assertEquals(2, data.path("saved").size());
        JsonNode bills = data.path("bills");
        assertEquals(2, bills.size(), "应为每名学生生成一张该月收费单");
        for (JsonNode bill : bills) {
            assertEquals("CREATED", bill.path("action").asText());
            assertEquals(MonthUtil.format(next), bill.path("month").asText());
            assertEquals("UNPAID", bill.path("status").asText());
            assertTrue(bill.path("billId").asLong() > 0);
        }

        // 课次 bill_id 回写，与账单条目一致
        for (JsonNode saved : data.path("saved")) {
            Lesson lesson = reload(saved.path("lessonId").asLong());
            assertNotNull(lesson.getBillId(), "保存后课次应回写 bill_id");
            assertEquals("PENDING", lesson.getStatus());
            long expectedBillId = -1;
            for (JsonNode bill : bills) {
                if (bill.path("studentId").asLong() == lesson.getStudentId()) {
                    expectedBillId = bill.path("billId").asLong();
                }
            }
            assertEquals(expectedBillId, lesson.getBillId().longValue());
        }

        List<Bill> billsInDb = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacher.getId())
                .eq(Bill::getMonth, MonthUtil.format(next)));
        assertEquals(2, billsInDb.size());
    }

    // ================================================================== 6.2 顺延补课

    @Test
    void deferMakeupArchivesOriginAndCreatesInheritingPendingLesson() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        String sourceMonth = MonthUtil.format(current.minusMonths(1));
        Bill bill = createBill(teacher.getId(), a.student().getId(), sourceMonth, "UNPAID");
        Lesson origin = deferredOrigin(a, sourceMonth, bill.getId());
        LocalDate date = next.atDay(15);

        JsonNode data = saveOk(next, List.of(
                deferMakeupChange("c1", origin.getId(), date, morning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("c1", saved.get(0).path("clientId").asText());
        assertEquals("DEFER_MAKEUP", saved.get(0).path("type").asText());
        long newLessonId = saved.get(0).path("lessonId").asLong();
        assertTrue(newLessonId > 0);
        assertTrue(saved.get(0).path("newLessonId").isNull());
        assertEquals(origin.getId(), saved.get(0).path("originLessonId").asLong());
        assertEquals(0, data.path("conflicts").size());

        // 原待排记录：DEFERRED_PENDING → DEFERRED_SCHEDULED，保留 bill_id 与留痕 remark
        Lesson archived = reload(origin.getId());
        assertEquals("DEFERRED_SCHEDULED", archived.getStatus());
        assertNull(archived.getLessonDate());
        assertEquals(bill.getId(), archived.getBillId());
        assertEquals("补至 " + date + " 上午 09:00-11:00（课次 " + newLessonId + "）", archived.getRemark());

        // 新待上课课次：继承 bill_id、origin_type=MAKEUP、origin 指向原待排、归属落点月
        Lesson created = reload(newLessonId);
        assertNotNull(created);
        assertEquals("PENDING", created.getStatus());
        assertEquals(a.student().getId(), created.getStudentId());
        assertEquals(a.course().getId(), created.getCourseId());
        assertEquals(date, created.getLessonDate());
        assertEquals(morning.getId(), created.getSlotId());
        assertEquals("MAKEUP", created.getOriginType());
        assertEquals(origin.getId(), created.getOriginLessonId());
        assertEquals(bill.getId(), created.getBillId());
        assertEquals(MonthUtil.format(next), created.getBelongMonth());

        JsonNode summary = data.path("deferredSummary");
        assertEquals(1, summary.path("totalCount").asInt());
        assertEquals(1, summary.path("placedCount").asInt());
        assertEquals(0, summary.path("leftCount").asInt());
        assertEquals(1, summary.path("items").size());
        JsonNode item = summary.path("items").get(0);
        assertEquals(origin.getId(), item.path("originLessonId").asLong());
        assertEquals("PLACED", item.path("outcome").asText());
        assertEquals(newLessonId, item.path("newLessonId").asLong());
        assertEquals(date.toString(), item.path("date").asText());
        assertEquals(morning.getId(), item.path("slotId").asLong());
        assertTrue(item.path("reason").isNull());
        assertTrue(data.path("bills").isEmpty(), "继承 bill_id 后不应重复生成收费单");

        // 网格中落点显示顺延补课生成的课次，顺延待补区已清空
        JsonNode grid = grid(chinese, next);
        assertEquals(0, grid.path("deferredTotal").asInt());
        JsonNode gridLesson = cellLesson(grid, date, morning.getId());
        assertEquals(newLessonId, gridLesson.path("id").asLong());
        assertEquals("MAKEUP", gridLesson.path("originType").asText());
    }

    @Test
    void deferMakeupConflictKeepsOriginPendingWhileOtherChangesSave() throws Exception {
        LocalDate conflictDate = next.atDay(10);
        LocalDate savedDate = next.atDay(11);
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 20000);
        Lesson occupant = newLesson(teacher.getId(), b.student().getId(), b.course().getId(),
                conflictDate, morning, "PENDING");
        Lesson origin = deferredOrigin(a, MonthUtil.format(current.minusMonths(1)), null);

        JsonNode data = saveOk(next, List.of(
                deferMakeupChange("c1", origin.getId(), conflictDate, morning.getId()),
                addChange("c2", a.student().getId(), savedDate, lateMorning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size(), "其余无冲突变更应正常保存");
        assertEquals("c2", saved.get(0).path("clientId").asText());
        assertEquals("ADD", saved.get(0).path("type").asText());

        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("c1", conflict.path("clientId").asText());
        assertEquals("DEFER_MAKEUP", conflict.path("type").asText());
        assertEquals("CELL_OCCUPIED", conflict.path("reason").asText());
        assertEquals(origin.getId(), conflict.path("originLessonId").asLong());
        assertEquals(occupant.getId(), conflict.path("occupant").path("lessonId").asLong());

        // 原记录保持顺延待排：任务 6.2 / api-contract §8.2 要求状态与无日期不变。
        // 注意：本次保存同时触发 next 月出账，backend-design §5.1（690–704）往月补计会把
        // bill_id IS NULL 且 belong_month < next 的未计费 DEFERRED_PENDING 纳入账单并回写 bill_id，
        // 因此 bill_id 可能被补计账单回写，不能断言其保持 null；只断言状态与日期不变。
        Lesson pendingOrigin = reload(origin.getId());
        assertEquals("DEFERRED_PENDING", pendingOrigin.getStatus());
        assertNull(pendingOrigin.getLessonDate());

        JsonNode summary = data.path("deferredSummary");
        assertEquals(1, summary.path("totalCount").asInt());
        assertEquals(0, summary.path("placedCount").asInt());
        assertEquals(1, summary.path("leftCount").asInt());
        JsonNode item = summary.path("items").get(0);
        assertEquals(origin.getId(), item.path("originLessonId").asLong());
        assertEquals("CONFLICT", item.path("outcome").asText());
        assertEquals("CELL_OCCUPIED", item.path("reason").asText());
        assertEquals("该格已有排课", item.path("reasonLabel").asText());
        assertTrue(item.path("newLessonId").isNull());
    }

    @Test
    void deferMakeupTracksMultipleOriginsAndRemainingCount() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 20000);
        Subject math = createSubject("数学", 2);
        Course bMath = addSubject(b.student(), math, 18000);
        Lesson originA = deferredOrigin(a, MonthUtil.format(current.minusMonths(2)), null);
        Lesson originB = newLesson(teacher.getId(), b.student().getId(), bMath.getId(),
                null, null, "DEFERRED_PENDING", null, MonthUtil.format(current.minusMonths(1)));

        JsonNode before = grid(chinese, next);
        assertEquals(2, before.path("deferredTotal").asInt());
        assertEquals(2, before.path("deferred").size());
        assertEquals(originA.getId(), before.path("deferred").get(0).path("originLessonId").asLong());
        assertEquals(MonthUtil.format(current.minusMonths(2)),
                before.path("deferred").get(0).path("sourceMonth").asText());
        assertEquals(originB.getId(), before.path("deferred").get(1).path("originLessonId").asLong());
        assertEquals("数学", before.path("deferred").get(1).path("subjectName").asText());

        LocalDate date = next.atDay(5);
        JsonNode first = saveOk(next, List.of(
                deferMakeupChange("c1", originA.getId(), date, morning.getId())));
        JsonNode firstSummary = first.path("deferredSummary");
        assertEquals(2, firstSummary.path("totalCount").asInt());
        assertEquals(1, firstSummary.path("placedCount").asInt());
        assertEquals(1, firstSummary.path("leftCount").asInt(), "另一条顺延继续挂账");
        assertEquals(2, firstSummary.path("items").size());
        assertEquals("PLACED", firstSummary.path("items").get(0).path("outcome").asText());
        JsonNode notPlaced = firstSummary.path("items").get(1);
        assertEquals(originB.getId(), notPlaced.path("originLessonId").asLong());
        assertEquals("NOT_PLACED", notPlaced.path("outcome").asText());
        assertTrue(notPlaced.path("newLessonId").isNull());
        assertTrue(notPlaced.path("reason").isNull());

        JsonNode after = grid(chinese, next);
        assertEquals(1, after.path("deferredTotal").asInt());
        assertEquals(1, after.path("deferred").size());
        assertEquals(originB.getId(), after.path("deferred").get(0).path("originLessonId").asLong());
        assertEquals(MonthUtil.format(current.minusMonths(1)),
                after.path("deferred").get(0).path("sourceMonth").asText());

        // 下一次保存（即使本次未排入任何顺延）弹窗数据仍提示剩余 1 节
        JsonNode second = saveOk(next, List.of());
        JsonNode secondSummary = second.path("deferredSummary");
        assertEquals(1, secondSummary.path("totalCount").asInt());
        assertEquals(0, secondSummary.path("placedCount").asInt());
        assertEquals(1, secondSummary.path("leftCount").asInt());
        assertEquals("NOT_PLACED", secondSummary.path("items").get(0).path("outcome").asText());
    }

    // ================================================================== 6.3 调课/取消/改学生

    @Test
    void moveReschedulesOriginalAndCreatesInheritingPending() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Bill bill = createBill(teacher.getId(), a.student().getId(), MonthUtil.format(next), "UNPAID");
        LocalDate fromDate = next.atDay(6);
        LocalDate toDate = next.atDay(7);
        Lesson original = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                fromDate, morning, "PENDING", bill.getId(), null);

        JsonNode data = saveOk(next, List.of(
                moveChange("c1", original.getId(), toDate, lateMorning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("MOVE", saved.get(0).path("type").asText());
        assertEquals(original.getId(), saved.get(0).path("lessonId").asLong());
        long newLessonId = saved.get(0).path("newLessonId").asLong();
        assertTrue(newLessonId > 0);
        assertTrue(saved.get(0).path("originLessonId").isNull());
        assertEquals(0, data.path("conflicts").size());

        Lesson archived = reload(original.getId());
        assertEquals("RESCHEDULED", archived.getStatus());
        assertEquals("调至 " + toDate + " 上午二 10:00-12:00", archived.getRemark());
        assertEquals(bill.getId(), archived.getBillId());

        Lesson created = reload(newLessonId);
        assertEquals("PENDING", created.getStatus());
        assertEquals(a.student().getId(), created.getStudentId());
        assertEquals(a.course().getId(), created.getCourseId());
        assertEquals(toDate, created.getLessonDate());
        assertEquals(lateMorning.getId(), created.getSlotId());
        assertEquals("RESCHEDULE", created.getOriginType());
        assertEquals(original.getId(), created.getOriginLessonId());
        assertEquals(bill.getId(), created.getBillId(), "调课新 PENDING 应继承原 bill_id");
        assertEquals(MonthUtil.format(next), created.getBelongMonth());
    }

    @Test
    void removeUnbilledLessonCancelsIt() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        LocalDate date = next.atDay(8);
        Lesson lesson = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, morning, "PENDING");

        JsonNode data = saveOk(next, List.of(removeChange("c1", lesson.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("REMOVE", saved.get(0).path("type").asText());
        assertEquals(lesson.getId(), saved.get(0).path("lessonId").asLong());
        assertEquals(0, data.path("conflicts").size());

        Lesson cancelled = reload(lesson.getId());
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals("取消排课", cancelled.getRemark());
        assertNull(cancelled.getBillId());
    }

    @Test
    void removeBilledLessonRejectedWithBilledCannotRemove() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        LocalDate date = next.atDay(8);
        Bill bill = createBill(teacher.getId(), a.student().getId(), MonthUtil.format(next), "UNPAID");
        Lesson lesson = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, morning, "PENDING", bill.getId(), null);

        JsonNode data = saveOk(next, List.of(removeChange("c1", lesson.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("REMOVE", conflict.path("type").asText());
        assertEquals("BILLED_CANNOT_REMOVE", conflict.path("reason").asText());
        assertEquals("已计费课次不可取消，请改调课或顺延", conflict.path("reasonLabel").asText());
        assertEquals(lesson.getId(), conflict.path("lessonId").asLong());
        assertEquals(date.toString(), conflict.path("date").asText());

        Lesson unchanged = reload(lesson.getId());
        assertEquals("PENDING", unchanged.getStatus());
        assertEquals(bill.getId(), unchanged.getBillId());
    }

    @Test
    void updateStudentAllowedWhenLessonUnbilled() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 15000);
        LocalDate date = next.atDay(9);
        Lesson original = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, morning, "PENDING");

        JsonNode data = saveOk(next, List.of(
                updateChange("c1", original.getId(), b.student().getId(), null, null)));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("UPDATE", saved.get(0).path("type").asText());
        assertEquals(original.getId(), saved.get(0).path("lessonId").asLong());
        long newLessonId = saved.get(0).path("newLessonId").asLong();
        assertTrue(newLessonId > 0);
        assertEquals(0, data.path("conflicts").size());

        Lesson cancelled = reload(original.getId());
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals("取消排课", cancelled.getRemark(), "原课次由 cancelUnbilled 置为 CANCELLED 并保留取消留痕");
        assertNull(cancelled.getBillId());

        Lesson created = reload(newLessonId);
        assertEquals("PENDING", created.getStatus());
        assertEquals(b.student().getId(), created.getStudentId());
        assertEquals(b.course().getId(), created.getCourseId());
        assertEquals(date, created.getLessonDate());
        assertEquals(morning.getId(), created.getSlotId());
        assertEquals("修改课次更换学生，自课次 " + original.getId(), created.getRemark());
        assertEquals(MonthUtil.format(next), created.getBelongMonth());

        // 保存后触发收费单生成，新学生课次回写 bill_id
        assertNotNull(created.getBillId(), "保存后新学生课次应经收费单生成回写 bill_id");
        assertEquals(1, billMapper.selectCount(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacher.getId())
                .eq(Bill::getStudentId, b.student().getId())
                .eq(Bill::getMonth, MonthUtil.format(next))).intValue());
    }

    @Test
    void updateStudentRejectedWhenLessonBilled() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 15000);
        LocalDate date = next.atDay(9);
        Bill bill = createBill(teacher.getId(), a.student().getId(), MonthUtil.format(next), "UNPAID");
        Lesson original = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, morning, "PENDING", bill.getId(), null);

        JsonNode data = saveOk(next, List.of(
                updateChange("c1", original.getId(), b.student().getId(), null, null)));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("UPDATE", conflict.path("type").asText());
        assertEquals("BILLED_CANNOT_CHANGE_STUDENT", conflict.path("reason").asText());
        assertEquals("已计费课次不可更换学生", conflict.path("reasonLabel").asText());
        assertEquals(original.getId(), conflict.path("lessonId").asLong());

        assertEquals("PENDING", reload(original.getId()).getStatus());
        assertEquals(0, lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacher.getId())
                .eq(Lesson::getStudentId, b.student().getId())).intValue(),
                "拒绝后不应为新学生生成课次");
    }

    @Test
    void updateDateOrSlotUsesMoveSemantics() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        LocalDate fromDate = next.atDay(9);
        LocalDate toDate = next.atDay(10);
        Lesson original = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                fromDate, morning, "PENDING");

        JsonNode data = saveOk(next, List.of(
                updateChange("c1", original.getId(), null, toDate, lateMorning.getId())));

        JsonNode saved = data.path("saved");
        assertEquals(1, saved.size());
        assertEquals("UPDATE", saved.get(0).path("type").asText());
        long newLessonId = saved.get(0).path("newLessonId").asLong();
        assertTrue(newLessonId > 0);
        assertEquals(0, data.path("conflicts").size());

        Lesson archived = reload(original.getId());
        assertEquals("RESCHEDULED", archived.getStatus());
        assertEquals("调至 " + toDate + " 上午二 10:00-12:00", archived.getRemark());

        Lesson created = reload(newLessonId);
        assertEquals("PENDING", created.getStatus());
        assertEquals(toDate, created.getLessonDate());
        assertEquals(lateMorning.getId(), created.getSlotId());
        assertEquals("RESCHEDULE", created.getOriginType());
        assertEquals(original.getId(), created.getOriginLessonId());
    }

    // ================================================================== 已知契约偏差（保留失败用例暴露问题）

    @Test
    void updateWithoutSlotIdFallsBackToDeletedSlotSnapshot() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Enrolled b = enroll("李四", chinese, 15000);
        Slot temp = createSlot(teacher.getId(), "临时时段", LocalTime.of(9, 0), LocalTime.of(11, 0), 9);
        LocalDate date = next.atDay(9);
        Lesson original = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                date, temp, "PENDING");
        // 删除时段模板：课次快照仍在，UPDATE 未传 slotId 时应按 backend-design §5.3 步骤 3 回退原快照
        slotMapper.deleteById(temp.getId());

        JsonNode data = saveOk(next, List.of(
                updateChange("c1", original.getId(), b.student().getId(), null, null)));

        assertEquals(0, data.path("conflicts").size(),
                "UPDATE 未传 slotId 且原时段模板已删除时应回退原课次快照，不应报 SLOT_NOT_FOUND");
        assertEquals(1, data.path("saved").size());
        long newLessonId = data.path("saved").get(0).path("newLessonId").asLong();
        Lesson created = reload(newLessonId);
        assertEquals("PENDING", created.getStatus());
        assertEquals(b.student().getId(), created.getStudentId());
        assertEquals(date, created.getLessonDate());
        assertEquals("临时时段", created.getSlotName());
        assertEquals(LocalTime.of(9, 0), created.getSlotStart());
        assertEquals(LocalTime.of(11, 0), created.getSlotEnd());
        assertEquals("CANCELLED", reload(original.getId()).getStatus());
    }

    @Test
    void deferMakeupOnNonPendingOriginReportsDeferredNotPending() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        Lesson handled = newLesson(teacher.getId(), a.student().getId(), a.course().getId(),
                null, null, "DEFERRED_SCHEDULED", null, MonthUtil.format(current.minusMonths(1)));

        JsonNode data = saveOk(next, List.of(
                deferMakeupChange("c1", handled.getId(), next.atDay(5), morning.getId())));

        assertEquals(0, data.path("saved").size());
        JsonNode conflicts = data.path("conflicts");
        assertEquals(1, conflicts.size());
        assertEquals("DEFERRED_NOT_PENDING", conflicts.get(0).path("reason").asText(),
                "按 backend-design §5.3 步骤 3：origin.status != DEFERRED_PENDING 应报 DEFERRED_NOT_PENDING，而非 LESSON_NOT_FOUND");
    }

    @Test
    void gridLessonExposesIsMakeupFieldPerContract() throws Exception {
        Enrolled a = enroll("张三", chinese, 20000);
        LocalDate date = next.atDay(12);
        newLesson(teacher.getId(), a.student().getId(), a.course().getId(), date, morning, "PENDING");

        JsonNode lesson = cellLesson(grid(chinese, next), date, morning.getId());
        assertFalse(lesson.isNull());
        assertTrue(lesson.has("isMakeup"),
                "api-contract §8.1 GridLessonVO 要求返回 isMakeup 字段；实际字段名: " + lesson.fieldNames().next());
        assertFalse(lesson.path("isMakeup").asBoolean());
    }
}
