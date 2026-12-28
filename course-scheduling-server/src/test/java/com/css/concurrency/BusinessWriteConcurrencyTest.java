package com.css.concurrency;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.dto.BillMarkPaidRequest;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.billing.service.BillService;
import com.css.billing.service.BillingService;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.billing.vo.BillGenerateResultVO;
import com.css.common.enums.BillGenerateAction;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.dto.LessonNoteRequest;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.mapper.LessonNoteMapper;
import com.css.lesson.service.LessonService;
import com.css.schedule.dto.ScheduleChangeRequest;
import com.css.schedule.dto.ScheduleSaveRequest;
import com.css.schedule.service.ScheduleService;
import com.css.schedule.vo.ScheduleSaveResultVO;
import com.css.slot.dto.SlotSaveRequest;
import com.css.slot.mapper.SlotMapper;
import com.css.slot.service.SlotService;
import com.css.slot.vo.SlotVO;
import com.css.student.dto.StudentStateRequest;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.student.service.StudentService;
import com.css.student.service.StudentStateService;
import com.css.student.vo.StudentStateResultVO;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * tasks 4.10：原业务写链路的数据库级并发保护回归测试。
 * <p>两个线程通过真实 Spring 事务 / 独立连接并发调用同一个（同一教师）业务入口，验证教师行锁 +
 * 条件更新/影响行数保护下，同一业务状态只生效一次、业务操作日志不重复。</p>
 */
class BusinessWriteConcurrencyTest extends AbstractApiTest {

    @Autowired private TeacherMapper teacherMapper;
    @Autowired private StudentMapper studentMapper;
    @Autowired private StudentPriceMapper studentPriceMapper;
    @Autowired private CourseMapper courseMapper;
    @Autowired private LessonMapper lessonMapper;
    @Autowired private LessonNoteMapper lessonNoteMapper;
    @Autowired private BillMapper billMapper;
    @Autowired private SlotMapper slotMapper;
    @Autowired private OperationLogMapper operationLogMapper;
    @Autowired private BillService billService;
    @Autowired private BillingService billingService;
    @Autowired private LessonService lessonService;
    @Autowired private ScheduleService scheduleService;
    @Autowired private StudentService studentService;
    @Autowired private StudentStateService studentStateService;
    @Autowired private SlotService slotService;

    // ------------------------------------------------------------------ 收费单

    @Test
    void concurrentMarkPaidOnlyOneSucceedsAndLogsOnce() throws Exception {
        Teacher teacher = newTeacher("13931000001");
        Student student = newStudent(teacher, "账单并发学生", 20000);
        Bill bill = newBill(teacher, student, "2026-11", 40000, "UNPAID");
        BillMarkPaidRequest req = new BillMarkPaidRequest(DateTimeUtil.today(), "并发标记已收", null);

        List<Outcome<Void>> outcomes = race(
                () -> {
                    billService.markPaid(teacher.getId(), SourceClient.WEB_ADMIN, bill.getId(), req);
                    return null;
                },
                () -> {
                    billService.markPaid(teacher.getId(), SourceClient.WEB_ADMIN, bill.getId(), req);
                    return null;
                });

        assertOneSuccessOneBizError(outcomes, ErrorCode.DOC_STATUS_NOT_ALLOWED);
        Bill after = billMapper.selectById(bill.getId());
        assertEquals("PAID", after.getStatus());
        assertEquals(DateTimeUtil.today(), after.getPaidDate());
        assertEquals(1, countLogs(teacher.getId(), OperationAction.BILL_MARK_PAID,
                OperationObjectType.BILL, bill.getId()), "标记已收日志应只写一条");
    }

    // ------------------------------------------------------------------ 课次状态

    @Test
    void concurrentLessonCompleteOnlyOneSucceedsAndLogsOnce() throws Exception {
        Teacher teacher = newTeacher("13931000002");
        Student student = newStudent(teacher, "课次并发学生", 20000);
        LocalDate today = DateTimeUtil.today();
        Lesson lesson = newLesson(teacher, student, today, LessonStatus.PENDING.getCode(), 90);

        List<Outcome<Void>> outcomes = race(
                () -> {
                    lessonService.complete(teacher.getId(), SourceClient.WEB_ADMIN, lesson.getId(), null);
                    return null;
                },
                () -> {
                    lessonService.complete(teacher.getId(), SourceClient.WEB_ADMIN, lesson.getId(), null);
                    return null;
                });

        assertOneSuccessOneBizError(outcomes, ErrorCode.STATE_NOT_ALLOWED);
        Lesson after = lessonMapper.selectById(lesson.getId());
        assertEquals(LessonStatus.COMPLETED.getCode(), after.getStatus());
        assertEquals(90, after.getActualMinutes());
        assertEquals(1, countLogs(teacher.getId(), OperationAction.LESSON_COMPLETE,
                OperationObjectType.LESSON, lesson.getId()), "完成日志应只写一条");
    }

    @Test
    void concurrentCreateNoteOnlyOneSucceeds() throws Exception {
        Teacher teacher = newTeacher("13931000003");
        Student student = newStudent(teacher, "课后记录并发学生", 20000);
        Lesson lesson = newLesson(teacher, student, DateTimeUtil.today(),
                LessonStatus.COMPLETED.getCode(), 90);
        LessonNoteRequest req = new LessonNoteRequest("并发内容", "并发作业", "并发反馈");

        List<Outcome<Void>> outcomes = race(
                () -> {
                    lessonService.createNote(teacher.getId(), lesson.getId(), req);
                    return null;
                },
                () -> {
                    lessonService.createNote(teacher.getId(), lesson.getId(), req);
                    return null;
                });

        assertOneSuccessOneBizError(outcomes, ErrorCode.NOTE_EXISTS);
        long noteRows = lessonNoteMapper.selectCount(new LambdaQueryWrapper<LessonNote>()
                .eq(LessonNote::getLessonId, lesson.getId()));
        assertEquals(1L, noteRows, "同一课次只能有一条课后记录");
    }

    // ------------------------------------------------------------------ 排课保存 + 出账重算

    @Test
    void concurrentScheduleAddSameCellKeepsOneLessonAndOneBill() throws Exception {
        Teacher teacher = newTeacher("13931000004");
        Student student = newStudent(teacher, "排课并发学生", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth month = YearMonth.from(today);
        String monthStr = MonthUtil.format(month);
        SlotVO slot = slotService.create(teacher.getId(), new SlotSaveRequest("并发时段", "09:00", "10:30"));
        ScheduleChangeRequest change = new ScheduleChangeRequest("c1", "ADD", student.getId(),
                today.toString(), slot.id(), null, null, null, null);

        List<Outcome<ScheduleSaveResultVO>> outcomes = race(
                () -> scheduleService.save(teacher.getId(), SourceClient.WEB_ADMIN,
                        new ScheduleSaveRequest(1L, monthStr, List.of(change))),
                () -> scheduleService.save(teacher.getId(), SourceClient.WEB_ADMIN,
                        new ScheduleSaveRequest(1L, monthStr, List.of(change))));

        assertEquals(2, outcomes.size());
        for (Outcome<ScheduleSaveResultVO> outcome : outcomes) {
            assertNull(outcome.error(), "排课并发应以冲突结果返回而不是异常: " + outcome.error());
        }
        long savedCount = outcomes.stream().mapToLong(o -> o.value().saved().size()).sum();
        long conflictCount = outcomes.stream().mapToLong(o -> o.value().conflicts().size()).sum();
        assertEquals(1L, savedCount, "同一空档只能保存一条排课");
        assertEquals(1L, conflictCount, "另一个线程应得到冲突结果");
        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacher.getId()));
        assertEquals(1, lessons.size(), "只能生成一条课次");
        assertNotNull(lessons.get(0).getBillId(), "保存后应生成/回写收费单");
        List<Bill> bills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacher.getId())
                .eq(Bill::getMonth, monthStr));
        assertEquals(1, bills.size(), "同一学生同一月份只能有一张收费单");
        assertEquals(1L, countLogs(teacher.getId(), OperationAction.LESSON_CREATE,
                OperationObjectType.LESSON, lessons.get(0).getId()), "新课次日志只写一条");
        assertEquals(1L, countLogs(teacher.getId(), OperationAction.BILL_GENERATE,
                OperationObjectType.BILL, bills.get(0).getId()), "生成收费单日志只写一条");
    }

    @Test
    void concurrentBillingGenerateForMonthCreatesSingleBillAndLog() throws Exception {
        Teacher teacher = newTeacher("13931000005");
        Student student = newStudent(teacher, "出账并发学生", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth month = YearMonth.from(today);
        String monthStr = MonthUtil.format(month);
        Lesson lesson = newLesson(teacher, student, today, LessonStatus.PENDING.getCode(), 90);

        List<Outcome<BillGenerateResultVO>> outcomes = race(
                () -> billingService.generateForMonth(teacher.getId(), month),
                () -> billingService.generateForMonth(teacher.getId(), month));

        for (Outcome<BillGenerateResultVO> outcome : outcomes) {
            assertNull(outcome.error(), "并发出账不应抛异常: " + outcome.error());
        }
        long created = outcomes.stream()
                .flatMap(o -> o.value().entries().stream())
                .filter(e -> BillGenerateAction.CREATED.getCode().equals(e.action()))
                .count();
        assertEquals(1L, created, "只允许一个线程创建收费单");
        List<Bill> bills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacher.getId())
                .eq(Bill::getMonth, monthStr));
        assertEquals(1, bills.size(), "并发出账只能产生一张收费单");
        assertEquals(bills.get(0).getId(), lessonMapper.selectById(lesson.getId()).getBillId());
        assertEquals(1L, countLogs(teacher.getId(), OperationAction.BILL_GENERATE,
                OperationObjectType.BILL, bills.get(0).getId()), "出账日志只写一条");
    }

    // ------------------------------------------------------------------ 学生状态

    @Test
    void concurrentStudentPauseOnlyOneSucceedsAndLogsOnce() throws Exception {
        Teacher teacher = newTeacher("13931000006");
        Student student = newStudent(teacher, "暂停并发学生", 20000);
        Lesson lesson = newLesson(teacher, student, DateTimeUtil.today(),
                LessonStatus.PENDING.getCode(), 90);
        StudentStateRequest req = new StudentStateRequest("并发暂停", null, "FAMILY", "测试暂停原因");

        List<Outcome<StudentStateResultVO>> outcomes = race(
                () -> studentStateService.pause(teacher.getId(), SourceClient.WEB_ADMIN, student.getId(), req),
                () -> studentStateService.pause(teacher.getId(), SourceClient.WEB_ADMIN, student.getId(), req));

        assertOneSuccessOneBizError(outcomes, ErrorCode.STUDENT_STATUS_NOT_ALLOWED);
        Student after = studentMapper.selectById(student.getId());
        assertEquals("PAUSED", after.getStatus());
        Lesson afterLesson = lessonMapper.selectById(lesson.getId());
        assertEquals(LessonStatus.PENDING.getCode(), afterLesson.getStatus());
        assertTrue(Boolean.TRUE.equals(afterLesson.getPausedPending()), "课次应标记暂停待排");
        assertEquals(1L, countLogs(teacher.getId(), OperationAction.STUDENT_PAUSE,
                OperationObjectType.STUDENT, student.getId()), "暂停主日志只写一条");
        assertEquals(1L, countLogs(teacher.getId(), OperationAction.LESSON_PAUSE_PENDING,
                OperationObjectType.LESSON, lesson.getId()), "暂停待排课次日志只写一条");
    }

    // ------------------------------------------------------------------ 时段

    @Test
    void concurrentSlotCreateAssignsDistinctSortOrders() throws Exception {
        Teacher teacher = newTeacher("13931000007");

        List<Outcome<SlotVO>> outcomes = race(
                () -> slotService.create(teacher.getId(), new SlotSaveRequest("时段甲", "09:00", "10:30")),
                () -> slotService.create(teacher.getId(), new SlotSaveRequest("时段乙", "11:00", "12:30")));

        for (Outcome<SlotVO> outcome : outcomes) {
            assertNull(outcome.error(), "并发新增时段不应失败: " + outcome.error());
            assertNotNull(outcome.value());
        }
        List<SlotVO> slots = slotService.list(teacher.getId());
        assertEquals(2, slots.size());
        Set<Integer> orders = slots.stream().map(SlotVO::sortOrder).collect(Collectors.toSet());
        assertEquals(Set.of(1, 2), orders, "教师锁内计算 sort_order，不应产生重复排序");
    }

    @Test
    void concurrentSlotDeleteOnlyOneSucceeds() throws Exception {
        Teacher teacher = newTeacher("13931000008");
        SlotVO slot = slotService.create(teacher.getId(), new SlotSaveRequest("待删除时段", "09:00", "10:30"));

        List<Outcome<Void>> outcomes = race(
                () -> {
                    slotService.delete(teacher.getId(), slot.id());
                    return null;
                },
                () -> {
                    slotService.delete(teacher.getId(), slot.id());
                    return null;
                });

        assertOneSuccessOneBizError(outcomes, ErrorCode.NOT_FOUND);
        assertEquals(0L, slotMapper.selectCount(new LambdaQueryWrapper<com.css.slot.entity.Slot>()
                .eq(com.css.slot.entity.Slot::getId, slot.id())));
    }

    // ------------------------------------------------------------------ 并发工具

    private record Outcome<T>(T value, Throwable error) {
        boolean success() {
            return error == null;
        }
    }

    @SafeVarargs
    private static <T> List<Outcome<T>> race(Callable<T>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch ready = new CountDownLatch(tasks.length);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Outcome<T>>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(go.await(15, TimeUnit.SECONDS), "等待同时开始超时");
                    try {
                        return new Outcome<>(task.call(), null);
                    } catch (Throwable ex) {
                        return new Outcome<T>(null, ex);
                    }
                }));
            }
            assertTrue(ready.await(15, TimeUnit.SECONDS), "并发线程未就绪");
            go.countDown();
            List<Outcome<T>> outcomes = new ArrayList<>();
            for (Future<Outcome<T>> future : futures) {
                outcomes.add(future.get(45, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private static <T> void assertOneSuccessOneBizError(List<Outcome<T>> outcomes, ErrorCode expected) {
        assertEquals(2, outcomes.size());
        List<Outcome<T>> succeeded = outcomes.stream().filter(Outcome::success).toList();
        List<Outcome<T>> failed = outcomes.stream().filter(o -> !o.success()).toList();
        assertEquals(1, succeeded.size(), "应恰有一个线程成功，实际结果：" + describe(outcomes));
        assertEquals(1, failed.size(), "应恰有一个线程失败，实际结果：" + describe(outcomes));
        Throwable error = failed.get(0).error();
        assertInstanceOf(BizException.class, error, "失败应为业务异常: " + error);
        assertEquals(expected, ((BizException) error).getErrorCode(), "业务错误码不符: " + error.getMessage());
        assertFalse(succeeded.get(0).value() == null && succeeded.get(0).error() != null);
    }

    private static String describe(List<? extends Outcome<?>> outcomes) {
        return outcomes.stream().map(o -> o.success() ? "OK" : o.error().toString())
                .collect(Collectors.joining(" | "));
    }

    private long countLogs(Long teacherId, OperationAction action, OperationObjectType type, Long objectId) {
        return operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getTeacherId, teacherId)
                .eq(OperationLog::getAction, action.getCode())
                .eq(OperationLog::getObjectType, type.getCode())
                .eq(OperationLog::getObjectId, objectId));
    }

    // ------------------------------------------------------------------ 造数

    private Teacher newTeacher(String phone) {
        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash("$2a$10$testpasswordhashtestpasswordhashtestpasswordhashtestpasswo");
        teacher.setName("并发老师");
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacherMapper.insert(teacher);
        assertNotNull(teacher.getId());
        return teacher;
    }

    private Student newStudent(Teacher teacher, String name, int unitPrice) {
        Student student = new Student();
        student.setName(name);
        student.setGender("UNKNOWN");
        student.setGradeCode("SENIOR_1");
        student.setStatus("ACTIVE");
        student.setAddress("");
        student.setParentName("");
        student.setParentPhone("");
        student.setSchool("");
        student.setRemark("");
        studentMapper.insert(student);
        assertNotNull(student.getId());
        Course course = new Course();
        course.setTeacherId(teacher.getId());
        course.setStudentId(student.getId());
        course.setSubjectId(1L);
        course.setStatus("ACTIVE");
        course.setRound(1);
        courseMapper.insert(course);
        StudentPrice price = new StudentPrice();
        price.setStudentId(student.getId());
        price.setSubjectId(1L);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return student;
    }

    private Lesson newLesson(Teacher teacher, Student student, LocalDate date, String status, int plannedMinutes) {
        Course course = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacher.getId())
                .eq(Course::getStudentId, student.getId())).get(0);
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacher.getId());
        lesson.setStudentId(student.getId());
        lesson.setCourseId(course.getId());
        lesson.setLessonDate(date);
        lesson.setSlotId(1L);
        lesson.setSlotName("上午");
        lesson.setSlotStart(LocalTime.of(9, 0));
        lesson.setSlotEnd(LocalTime.of(10, 30));
        lesson.setPlannedMinutes(plannedMinutes);
        lesson.setStatus(status);
        lesson.setBillId(null);
        lesson.setOriginType("NEW");
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setShortMinutes(0);
        lesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        assertNotNull(lesson.getId());
        return lesson;
    }

    private Bill newBill(Teacher teacher, Student student, String month, int total, String status) {
        Bill bill = new Bill();
        bill.setTeacherId(teacher.getId());
        bill.setStudentId(student.getId());
        bill.setMonth(month);
        bill.setTotalAmount(total);
        bill.setStatus(status);
        bill.setPaidDate(null);
        bill.setRemark("");
        billMapper.insert(bill);
        assertNotNull(bill.getId());
        return bill;
    }
}
