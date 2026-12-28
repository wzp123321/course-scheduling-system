package com.css.workbench;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.StudentPriceMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 工作台新增接口集成测试：月度小结、收款月已收列表、工作台学生精简目录。
 * 每个测试方法在 WorkbenchTestSupport 的 @Transactional 事务内造数并回滚。
 */
class WorkbenchWorkspaceApiTest extends WorkbenchTestSupport {

    @Autowired protected BillMapper billMapper;
    @Autowired protected BillItemMapper billItemMapper;
    @Autowired protected BillDeductionMapper billDeductionMapper;
    @Autowired protected StudentPriceMapper studentPriceMapper;

    // ------------------------------------------------------------------ 月度小结

    @Test
    void monthSummaryAggregatesByLessonDateAndPaidDateWithSixMonthTrend() throws Exception {
        Teacher a = createTeacher("汇总老师甲");
        Teacher b = createTeacher("汇总老师乙");
        long chinese = subject("语文").getId();
        Student sa = createStudent("汇总学生甲");
        Student sb = createStudent("汇总学生乙");
        var ca = createCourse(a.getId(), sa.getId(), chinese);
        var cb = createCourse(b.getId(), sb.getId(), chinese);

        YearMonth target = YearMonth.of(2026, 6);
        YearMonth first = target.minusMonths(5);
        YearMonth third = target.minusMonths(3);
        String targetText = MonthUtil.format(target);

        // 所选月课次：belong_month 故意与 lesson_date 所在月不一致，验证按 lesson_date 归属
        createLesson(a.getId(), ca.getId(), "COMPLETED", target.atDay(5), false, LocalTime.of(9, 0), "2026-05");
        createLesson(a.getId(), ca.getId(), "PARTIAL", target.atDay(6), false, LocalTime.of(10, 0), "2026-07");
        createLesson(a.getId(), ca.getId(), "PENDING", target.atDay(7), false, LocalTime.of(11, 0), "2026-05");
        createLesson(a.getId(), ca.getId(), "PENDING", target.atDay(8), true, LocalTime.of(12, 0), targetText);
        createLesson(a.getId(), ca.getId(), "DEFERRED_PENDING", target.atDay(9), false, LocalTime.of(13, 0), targetText);
        createLesson(a.getId(), ca.getId(), "LEAVE", target.atDay(10), false, LocalTime.of(14, 0), targetText);
        createLesson(a.getId(), ca.getId(), "CANCELLED", target.atDay(11), false, LocalTime.of(15, 0), targetText);
        // belong_month 属于所选月，但 lesson_date 不在所选月 → 不计入所选月
        createLesson(a.getId(), ca.getId(), "COMPLETED", target.minusMonths(1).atDay(20), false,
                LocalTime.of(9, 0), targetText);
        createLesson(a.getId(), ca.getId(), "COMPLETED", target.plusMonths(1).atDay(1), false,
                LocalTime.of(9, 0), targetText);
        // 跨教师 → 不计入当前教师
        createLesson(b.getId(), cb.getId(), "COMPLETED", target.atDay(5), false, LocalTime.of(9, 0), targetText);

        // trend 月份：2026-01 与 2026-03
        createLesson(a.getId(), ca.getId(), "COMPLETED", first.atDay(10), false, LocalTime.of(9, 0), MonthUtil.format(first));
        createLesson(a.getId(), ca.getId(), "PARTIAL", first.atDay(11), false, LocalTime.of(9, 0), MonthUtil.format(first));
        createLesson(a.getId(), ca.getId(), "PENDING", first.atDay(12), false, LocalTime.of(9, 0), MonthUtil.format(first));
        createLesson(a.getId(), ca.getId(), "COMPLETED", third.atDay(3), false, LocalTime.of(9, 0), MonthUtil.format(third));

        // 所选收款月：账单月份跨 2026-01..03，均按 paid_date=2026-06 归入所选月
        insertBill(a.getId(), sa.getId(), "2026-01", 120000, "PAID", target.atDay(10));
        insertBill(a.getId(), sa.getId(), "2026-02", 250000, "PAID", target.atDay(20));
        insertBill(a.getId(), sa.getId(), "2026-03", 314000, "PAID", target.atDay(28));
        // 仅 PAID 计入实收
        Student unpaidStudent = createStudent("未收账单学生");
        insertBill(a.getId(), unpaidStudent.getId(), targetText, 99999, "UNPAID", target.atDay(10));
        Student cancelledStudent = createStudent("已取消账单学生");
        insertBill(a.getId(), cancelledStudent.getId(), targetText, 88888, "CANCELLED", target.atDay(11));
        // 收费单月份属于所选月，但 paid_date 不在所选月 → 不计入
        Student paidMayStudent = createStudent("五月收款学生");
        insertBill(a.getId(), paidMayStudent.getId(), targetText, 88888, "PAID", target.minusMonths(1).atDay(31));
        Student paidJulyStudent = createStudent("七月收款学生");
        insertBill(a.getId(), paidJulyStudent.getId(), targetText, 77777, "PAID", target.plusMonths(1).atDay(1));
        // 跨教师 → 不计入
        insertBill(b.getId(), sb.getId(), targetText, 55555, "PAID", target.atDay(10));

        // trend 的实收：按 paid_date 归属 2026-01 / 2026-03，账单月份故意不同
        insertBill(a.getId(), sa.getId(), "2025-12", 50000, "PAID", first.atDay(15));
        insertBill(a.getId(), sa.getId(), "2026-04", 70000, "PAID", third.atDay(20));

        JsonNode data = dataOf(getResult(a.getId(), "/api/workbench/month-summary", "month", targetText));

        assertEquals(targetText, data.path("month").asText());
        assertEquals(2, data.path("taughtCount").asInt(), "COMPLETED + PARTIAL 各计 1 节，按 lesson_date 归属");
        assertEquals(5, data.path("scheduledCount").asInt(), "PENDING×2（含暂停）+ COMPLETED + PARTIAL + DEFERRED_PENDING");
        assertEquals(1, data.path("partialCount").asInt(), "PARTIAL 计 1 节且单独计数");
        assertEquals(684000L, data.path("receivedAmount").asLong(), "120000+250000+314000，按 paid_date 且仅 PAID");
        assertEquals(3, data.path("receivedCount").asInt(), "只数所选收款月内 PAID 账单");

        JsonNode trend = data.path("trend");
        assertEquals(6, trend.size(), "固定 6 个月");
        assertEquals(3, trend.get(0).size(), "趋势项仅 month/taughtCount/receivedAmount");
        for (int i = 0; i < 6; i++) {
            assertEquals(MonthUtil.format(target.minusMonths(5 - i)), trend.get(i).path("month").asText(),
                    "trend 月份升序、连续且末项为所选月");
        }
        assertEquals(2, trend.get(0).path("taughtCount").asInt());
        assertEquals(50000L, trend.get(0).path("receivedAmount").asLong());
        assertEquals(0, trend.get(1).path("taughtCount").asInt());
        assertEquals(0L, trend.get(1).path("receivedAmount").asLong());
        assertEquals(1, trend.get(2).path("taughtCount").asInt());
        assertEquals(70000L, trend.get(2).path("receivedAmount").asLong());
        assertEquals(0, trend.get(3).path("taughtCount").asInt());
        assertEquals(0L, trend.get(3).path("receivedAmount").asLong());
        assertEquals(1, trend.get(4).path("taughtCount").asInt(), "5 月 COMPLETED 按 lesson_date 计入 5 月而非 belong_month");
        assertEquals(88888L, trend.get(4).path("receivedAmount").asLong(),
                "收费单月份属于所选月但 5 月收款的账单计入 5 月趋势");
        assertEquals(2, trend.get(5).path("taughtCount").asInt());
        assertEquals(684000L, trend.get(5).path("receivedAmount").asLong());

        // month 空/缺省取服务端东八区当月，trend 末项为当月
        YearMonth current = DateTimeUtil.currentMonth();
        JsonNode defaultData = dataOf(getResult(a.getId(), "/api/workbench/month-summary"));
        assertEquals(MonthUtil.format(current), defaultData.path("month").asText());
        assertEquals(6, defaultData.path("trend").size());
        assertEquals(MonthUtil.format(current), defaultData.path("trend").get(5).path("month").asText());

        assertEquals(40002, jsonOf(getResult(a.getId(), "/api/workbench/month-summary", "month", "2026-13"))
                .path("code").asInt());
        MvcResult noToken = mockMvc.perform(post("/api/workbench/month-summary").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).path("code").asInt());
    }

    // ------------------------------------------------------------------ 收款月已收列表

    @Test
    void paidMonthFiltersAndOrdersByPaidDateWithFullTotalAndPaging() throws Exception {
        Teacher a = createTeacher("收款月老师甲");
        Teacher b = createTeacher("收款月老师乙");
        long chinese = subject("语文").getId();
        String targetText = "2026-06";
        LocalDate targetStart = LocalDate.of(2026, 6, 1);

        Student s1 = createStudent("已收学生一");
        Student s2 = createStudent("已收学生二");
        Student s3 = createStudent("已收学生三");
        Bill p1 = insertBill(a.getId(), s1.getId(), "2026-04", 100000, "PAID", targetStart.plusDays(4));
        Bill p2 = insertBill(a.getId(), s2.getId(), "2026-05", 200000, "PAID", targetStart.plusDays(4));
        Bill p3 = insertBill(a.getId(), s3.getId(), "2026-04", 300000, "PAID", targetStart.plusDays(19));

        // 非 PAID 即使 paid_date 在所选月也不计入
        Student s4 = createStudent("未收学生");
        Student s5 = createStudent("已取消学生");
        insertBill(a.getId(), s4.getId(), "2026-04", 50000, "UNPAID", targetStart.plusDays(9));
        insertBill(a.getId(), s5.getId(), "2026-04", 40000, "CANCELLED", targetStart.plusDays(8));
        // PAID 但 paid_date 不在所选月（即使 bill.month 是所选月）也不计入
        Student s6 = createStudent("上月收款学生");
        Student s7 = createStudent("下月收款学生");
        insertBill(a.getId(), s6.getId(), targetText, 250000, "PAID", targetStart.minusDays(1));
        insertBill(a.getId(), s7.getId(), targetText, 99999, "PAID", targetStart.plusMonths(1));
        // 其他教师的已收账单不计入
        Student sb = createStudent("其他教师已收学生");
        insertBill(b.getId(), sb.getId(), "2026-04", 77777, "PAID", targetStart.plusDays(4));

        // p1 挂明细与折价，验证复用 toListItem 的装配结果
        StudentPrice price = insertPrice(s1.getId(), chinese, 10000);
        assertNotNull(price.getId());
        var c1 = createCourse(a.getId(), s1.getId(), chinese);
        Lesson deductionLesson = createLesson(a.getId(), c1.getId(), "PARTIAL", targetStart.plusDays(3),
                false, LocalTime.of(9, 0), "2026-04");
        insertBillItem(p1.getId(), chinese, 10000, 10, "NORMAL", "2026-04");
        insertDeduction(p1.getId(), deductionLesson.getId(), s1.getId(), chinese, "2026-04", 5000);

        JsonNode full = dataOf(getResult(a.getId(), "/api/bills/paid-month", "month", targetText));
        assertEquals(targetText, full.path("month").asText());
        assertEquals(3, full.path("total").asLong(), "仅当前教师、PAID、paid_date 在所选月");
        assertEquals(600000L, full.path("totalAmount").asLong(), "100000+200000+300000，全部匹配行合计");
        assertEquals(1, full.path("page").asInt());
        assertEquals(20, full.path("size").asInt());
        assertEquals(3, full.path("bills").size());
        assertEquals(p1.getId(), full.path("bills").get(0).path("id").asLong(), "paid_date ASC, id ASC");
        assertEquals(p2.getId(), full.path("bills").get(1).path("id").asLong());
        assertEquals(p3.getId(), full.path("bills").get(2).path("id").asLong());

        JsonNode first = full.path("bills").get(0);
        assertEquals("2026-04", first.path("month").asText(), "跨账单月份也按收款日期进入所选月");
        assertEquals("2026-06-05", first.path("paidDate").asText());
        assertEquals(s1.getName(), first.path("studentName").asText());
        assertEquals("PAID", first.path("status").asText());
        assertEquals("已收", first.path("statusLabel").asText());
        assertEquals(100000, first.path("totalAmount").asInt());
        assertEquals(1, first.path("items").size());
        JsonNode item = first.path("items").get(0);
        assertEquals(chinese, item.path("subjectId").asLong());
        assertEquals("语文", item.path("subjectName").asText());
        assertEquals("NORMAL", item.path("itemType").asText());
        assertEquals("正常计费", item.path("itemTypeLabel").asText());
        assertEquals("2026-04", item.path("sourceMonth").asText());
        assertEquals(10, item.path("lessonCount").asInt());
        assertEquals(10000, item.path("unitPrice").asInt());
        assertEquals(100000, item.path("subtotal").asInt());
        assertEquals(5000, first.path("deductionTotal").asInt());
        assertEquals(1, first.path("deductions").size());
        JsonNode deduction = first.path("deductions").get(0);
        assertEquals("语文", deduction.path("subjectName").asText());
        assertEquals(targetStart.plusDays(3).toString(), deduction.path("sourceLessonDate").asText());
        assertEquals(5000, deduction.path("deductionAmount").asInt());

        JsonNode page1 = dataOf(getResult(a.getId(), "/api/bills/paid-month",
                "month", targetText, "page", "1", "size", "2"));
        assertEquals(3, page1.path("total").asLong());
        assertEquals(600000L, page1.path("totalAmount").asLong(), "分页不影响全部匹配金额合计");
        assertEquals(1, page1.path("page").asInt());
        assertEquals(2, page1.path("size").asInt());
        assertEquals(2, page1.path("bills").size());
        assertEquals(p1.getId(), page1.path("bills").get(0).path("id").asLong());
        assertEquals(p2.getId(), page1.path("bills").get(1).path("id").asLong());

        JsonNode page2 = dataOf(getResult(a.getId(), "/api/bills/paid-month",
                "month", targetText, "page", "2", "size", "2"));
        assertEquals(3, page2.path("total").asLong());
        assertEquals(600000L, page2.path("totalAmount").asLong());
        assertEquals(1, page2.path("bills").size());
        assertEquals(p3.getId(), page2.path("bills").get(0).path("id").asLong());

        JsonNode beyond = dataOf(getResult(a.getId(), "/api/bills/paid-month",
                "month", targetText, "page", "5", "size", "2"));
        assertEquals(3, beyond.path("total").asLong());
        assertEquals(600000L, beyond.path("totalAmount").asLong());
        assertEquals(0, beyond.path("bills").size());

        // month 空/缺省取服务端当月（独立教师，避免受上面固定月份数据影响）
        Teacher c = createTeacher("默认收款月老师");
        Student sc = createStudent("默认月学生");
        YearMonth current = DateTimeUtil.currentMonth();
        Bill currentBill = insertBill(c.getId(), sc.getId(), MonthUtil.format(current), 12345, "PAID", DateTimeUtil.today());
        JsonNode defaultData = dataOf(getResult(c.getId(), "/api/bills/paid-month"));
        assertEquals(MonthUtil.format(current), defaultData.path("month").asText());
        assertEquals(1, defaultData.path("total").asLong());
        assertEquals(12345L, defaultData.path("totalAmount").asLong());
        assertEquals(currentBill.getId(), defaultData.path("bills").get(0).path("id").asLong());
        JsonNode blankMonth = dataOf(getResult(c.getId(), "/api/bills/paid-month", "month", ""));
        assertEquals(MonthUtil.format(current), blankMonth.path("month").asText());
        assertEquals(1, blankMonth.path("total").asLong());

        // 参数校验：非法月 40002、分页 40001、未登录 40101
        assertEquals(40002, jsonOf(getResult(a.getId(), "/api/bills/paid-month", "month", "2026-13"))
                .path("code").asInt());
        assertEquals(40002, jsonOf(getResult(a.getId(), "/api/bills/paid-month", "month", "not-a-month"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/bills/paid-month", "page", "0"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/bills/paid-month", "size", "101"))
                .path("code").asInt());
        MvcResult noToken = mockMvc.perform(post("/api/bills/paid-month").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).path("code").asInt());
    }

    // ------------------------------------------------------------------ 工作台学生目录

    @Test
    void studentsReuseFiltersAndExposePricesAndLatestTaughtLesson() throws Exception {
        Teacher a = createTeacher("学生目录老师甲");
        Teacher b = createTeacher("学生目录老师乙");
        long chinese = subject("语文").getId();
        long math = subject("数学").getId();
        long english = subject("英语").getId();
        LocalDate today = DateTimeUtil.today();
        YearMonth current = DateTimeUtil.currentMonth();

        Student zhang = createStudent("张同学");
        var zhangChinese = createCourse(a.getId(), zhang.getId(), chinese);
        createCourse(a.getId(), zhang.getId(), math);
        insertPrice(zhang.getId(), chinese, 12000);
        insertPrice(zhang.getId(), math, 8000);

        // 最近已上：同一天 COMPLETED 取 slotStart 更晚者；未来/非 TAUGHT/非当前教师均不得选中
        LocalDate latestDate = today.minusDays(2);
        Lesson morning = createLesson(a.getId(), zhangChinese.getId(), "COMPLETED", latestDate, false,
                LocalTime.of(9, 0), MonthUtil.format(YearMonth.from(latestDate)));
        Lesson later = createLesson(a.getId(), zhangChinese.getId(), "COMPLETED", latestDate, false,
                LocalTime.of(10, 0), MonthUtil.format(YearMonth.from(latestDate)));
        assertTrue(later.getId() > morning.getId());
        createLesson(a.getId(), zhangChinese.getId(), "PARTIAL", today.minusDays(3), false,
                LocalTime.of(9, 0), MonthUtil.format(YearMonth.from(today.minusDays(3))));
        LocalDate tomorrow = today.plusDays(1);
        createLesson(a.getId(), zhangChinese.getId(), "COMPLETED", tomorrow, false,
                LocalTime.of(12, 0), MonthUtil.format(YearMonth.from(tomorrow)));
        createLesson(a.getId(), zhangChinese.getId(), "PENDING", today.minusDays(1), false,
                LocalTime.of(12, 0), MonthUtil.format(current));
        createLesson(a.getId(), zhangChinese.getId(), "CANCELLED", today.minusDays(1), false,
                LocalTime.of(12, 0), MonthUtil.format(current));
        // 课程唯一键按 student+subject+round，不按教师；用另一学科造乙老师给该生上的课
        var bForZhang = createCourse(b.getId(), zhang.getId(), english);
        createLesson(b.getId(), bForZhang.getId(), "COMPLETED", today, false,
                LocalTime.of(12, 0), MonthUtil.format(current));

        Student li = createStudent("李同学");
        var liChinese = createCourse(a.getId(), li.getId(), chinese);
        insertPrice(li.getId(), chinese, 9000);
        createLesson(a.getId(), liChinese.getId(), "PARTIAL", today.minusDays(1), false,
                LocalTime.of(9, 0), MonthUtil.format(current));
        li.setStatus("PAUSED");
        studentMapper.updateById(li);

        Student zhangXiao = createStudent("张小明");
        var zhangXiaoChinese = createCourse(a.getId(), zhangXiao.getId(), chinese);
        createLesson(a.getId(), zhangXiaoChinese.getId(), "PENDING", today.minusDays(1), false,
                LocalTime.of(9, 0), MonthUtil.format(current)); // 仅 PENDING，不算已上
        zhangXiao.setStatus("WITHDRAWN");
        studentMapper.updateById(zhangXiao);

        Student zhao = createStudent("赵无课");
        createCourse(a.getId(), zhao.getId(), chinese);
        insertPrice(zhao.getId(), chinese, 15000);

        Student wang = createStudent("王隔离");
        var wangChinese = createCourse(b.getId(), wang.getId(), chinese);
        insertPrice(wang.getId(), chinese, 15000);
        Lesson wangLesson = createLesson(b.getId(), wangChinese.getId(), "COMPLETED", today.minusDays(1), false,
                LocalTime.of(9, 0), MonthUtil.format(current));

        // keyword=张 命中张同学、张小明；保留 PageResult 外壳
        JsonNode zhangPage = dataOf(getResult(a.getId(), "/api/workbench/students", "keyword", "张"));
        assertEquals(2, zhangPage.path("total").asLong());
        assertEquals(2, zhangPage.path("list").size());
        assertEquals(1, zhangPage.path("page").asInt());
        assertEquals(20, zhangPage.path("size").asInt());

        JsonNode zhangItem = findById(zhangPage.path("list"), zhang.getId());
        assertNotNull(zhangItem, "keyword 命中当前教师名下学生");
        assertEquals("张同学", zhangItem.path("name").asText());
        assertEquals("ACTIVE", zhangItem.path("status").asText());
        assertEquals("在读", zhangItem.path("statusLabel").asText());
        JsonNode prices = zhangItem.path("prices");
        assertEquals(2, prices.size());
        assertEquals(chinese, prices.get(0).path("subjectId").asLong());
        assertEquals("语文", prices.get(0).path("subjectName").asText());
        assertEquals(12000, prices.get(0).path("unitPrice").asInt());
        assertEquals(math, prices.get(1).path("subjectId").asLong());
        assertEquals("数学", prices.get(1).path("subjectName").asText());
        assertEquals(8000, prices.get(1).path("unitPrice").asInt());
        assertEquals(latestDate.toString(), zhangItem.path("lastLessonDate").asText(),
                "取最近 TAUGHT 且不晚于今天，不取 PENDING/未来/其他教师");
        assertEquals("COMPLETED", zhangItem.path("lastLessonStatus").asText());
        assertEquals("已完成", zhangItem.path("lastLessonStatusLabel").asText());

        // keyword + status 组合：张同学 ACTIVE 一个
        JsonNode activeZhang = dataOf(getResult(a.getId(), "/api/workbench/students",
                "keyword", "张", "status", "ACTIVE"));
        assertEquals(1, activeZhang.path("total").asLong());
        assertEquals(zhang.getId(), activeZhang.path("list").get(0).path("id").asLong());

        // status=PAUSED：李同学，最近已上为 PARTIAL，标签走 LessonStatusView.labelOf(status,false)
        JsonNode paused = dataOf(getResult(a.getId(), "/api/workbench/students", "status", "PAUSED"));
        assertEquals(1, paused.path("total").asLong());
        JsonNode liItem = paused.path("list").get(0);
        assertEquals(li.getId(), liItem.path("id").asLong());
        assertEquals("暂停", liItem.path("statusLabel").asText());
        assertEquals(today.minusDays(1).toString(), liItem.path("lastLessonDate").asText());
        assertEquals("PARTIAL", liItem.path("lastLessonStatus").asText());
        assertEquals("部分上课", liItem.path("lastLessonStatusLabel").asText());

        // 无已上课次：lastLesson* 三字段仍存在且为 null，prices 正常返回
        JsonNode zhaoPage = dataOf(getResult(a.getId(), "/api/workbench/students", "keyword", "赵无课"));
        assertEquals(1, zhaoPage.path("total").asLong());
        JsonNode zhaoItem = zhaoPage.path("list").get(0);
        assertTrue(zhaoItem.has("lastLessonDate"));
        assertTrue(zhaoItem.path("lastLessonDate").isNull());
        assertTrue(zhaoItem.has("lastLessonStatus"));
        assertTrue(zhaoItem.path("lastLessonStatus").isNull());
        assertTrue(zhaoItem.has("lastLessonStatusLabel"));
        assertTrue(zhaoItem.path("lastLessonStatusLabel").isNull());
        assertEquals(1, zhaoItem.path("prices").size());
        assertEquals(15000, zhaoItem.path("prices").get(0).path("unitPrice").asInt());

        // 教师隔离：乙老师名下学生不出现在甲老师目录，即使乙老师名下有已上课次
        JsonNode wangPage = dataOf(getResult(a.getId(), "/api/workbench/students", "keyword", "王隔离"));
        assertEquals(0, wangPage.path("total").asLong());
        assertEquals(0, wangPage.path("list").size());
        assertTrue(wangLesson.getId() > 0);

        // 分页：两页各 1 条、无重复、total 不变
        JsonNode p1 = dataOf(getResult(a.getId(), "/api/workbench/students",
                "keyword", "张", "page", "1", "size", "1"));
        JsonNode p2 = dataOf(getResult(a.getId(), "/api/workbench/students",
                "keyword", "张", "page", "2", "size", "1"));
        assertEquals(2, p1.path("total").asLong());
        assertEquals(1, p1.path("list").size());
        assertEquals(1, p1.path("page").asInt());
        assertEquals(1, p1.path("size").asInt());
        assertEquals(2, p2.path("total").asLong());
        assertEquals(1, p2.path("list").size());
        assertNotEquals(p1.path("list").get(0).path("id").asLong(), p2.path("list").get(0).path("id").asLong());

        // 参数校验沿用 StudentService.page：非法状态/分页 40001，未登录 40101
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/students", "status", "BAD_STATUS"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/students", "page", "0"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/students", "size", "101"))
                .path("code").asInt());
        MvcResult noToken = mockMvc.perform(post("/api/workbench/students").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).path("code").asInt());
    }

    // ------------------------------------------------------------------ 造数

    private Bill insertBill(Long teacherId, Long studentId, String month, int total, String status, LocalDate paidDate) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(month);
        bill.setTotalAmount(total);
        bill.setStatus(status);
        bill.setPaidDate(paidDate);
        bill.setRemark("");
        billMapper.insert(bill);
        return bill;
    }

    private BillItem insertBillItem(Long billId, Long subjectId, int unitPrice, int lessonCount,
                                    String itemType, String sourceMonth) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(subjectId);
        item.setItemType(itemType);
        item.setSourceMonth(sourceMonth);
        item.setLessonCount(lessonCount);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(unitPrice * lessonCount);
        billItemMapper.insert(item);
        return item;
    }

    private BillDeduction insertDeduction(Long billId, Long lessonId, Long studentId, Long subjectId,
                                          String sourceMonth, int deductionAmount) {
        BillDeduction deduction = new BillDeduction();
        deduction.setBillId(billId);
        deduction.setLessonId(lessonId);
        deduction.setStudentId(studentId);
        deduction.setSubjectId(subjectId);
        deduction.setSourceMonth(sourceMonth);
        deduction.setShortMinutes(60);
        deduction.setPlannedMinutes(120);
        deduction.setDeductionAmount(deductionAmount);
        billDeductionMapper.insert(deduction);
        return deduction;
    }

    private StudentPrice insertPrice(Long studentId, Long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return price;
    }

    private static JsonNode findById(JsonNode list, long id) {
        for (JsonNode node : list) {
            if (node.path("id").asLong() == id) {
                return node;
            }
        }
        return null;
    }
}
