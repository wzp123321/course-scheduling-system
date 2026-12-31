package com.css.workbench;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillItem;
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

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作台课次折价单价快照 unitPrice（api-contract.md §14 WorkbenchLessonVO）：
 * billId 非空取收费单该学科明细行单价（优先 NORMAL），否则取学生当前该学科单价，取不到为 null。
 */
class WorkbenchUnitPriceApiTest extends WorkbenchTestSupport {

    @Autowired private BillMapper billMapper;
    @Autowired private BillItemMapper billItemMapper;
    @Autowired private StudentPriceMapper studentPriceMapper;

    private Bill bill(Long teacherId, Long studentId, String month) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(month);
        bill.setTotalAmount(0);
        bill.setStatus("UNPAID");
        bill.setRemark("");
        billMapper.insert(bill);
        return bill;
    }

    private void billItem(Long billId, Long subjectId, String itemType, int unitPrice) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(subjectId);
        item.setItemType(itemType);
        item.setSourceMonth(MonthUtil.format(DateTimeUtil.currentMonth()));
        item.setLessonCount(1);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(unitPrice);
        billItemMapper.insert(item);
    }

    private StudentPrice studentPrice(Long studentId, Long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
        return price;
    }

    private JsonNode lessonNode(JsonNode data, long lessonId) {
        for (JsonNode node : data.path("lessons")) {
            if (node.path("lessonId").asLong() == lessonId) {
                return node;
            }
        }
        throw new AssertionError("lesson not found: " + lessonId);
    }

    @Test
    void unitPricePrefersBillNormalItemThenFallsBackToStudentPriceOrNull() throws Exception {
        Teacher teacher = createTeacher("王老师");
        long chinese = subject("语文").getId();
        long math = subject("数学").getId();
        Student student = createStudent("甲");
        var chineseCourse = createCourse(teacher.getId(), student.getId(), chinese);
        var mathCourse = createCourse(teacher.getId(), student.getId(), math);
        LocalDate today = DateTimeUtil.today();
        String curText = MonthUtil.format(DateTimeUtil.currentMonth());

        // 1) 已计费课次：收费单明细含 PRIOR_MONTH(10000) 与 NORMAL(20000) → 取 NORMAL 单价
        Bill billed = bill(teacher.getId(), student.getId(), curText);
        billItem(billed.getId(), chinese, "PRIOR_MONTH", 10000);
        billItem(billed.getId(), chinese, "NORMAL", 20000);
        Lesson billedLesson = createLesson(teacher.getId(), chineseCourse.getId(), "PENDING", today, false,
                LocalTime.of(9, 0), curText);
        billedLesson.setBillId(billed.getId());
        lessonMapper.updateById(billedLesson);

        // 2) 未计费课次：该生该学科当前单价 18000
        studentPrice(student.getId(), math, 18000);
        Lesson unbilledLesson = createLesson(teacher.getId(), mathCourse.getId(), "PENDING", today, false,
                LocalTime.of(10, 0), curText);

        // 3) 未计费且无学生单价：语文未设 student_price、billId 为空 → null
        Lesson noPriceLesson = createLesson(teacher.getId(), chineseCourse.getId(), "PENDING", today, false,
                LocalTime.of(11, 0), curText);

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/month-lessons", "month", curText));

        JsonNode billedNode = lessonNode(data, billedLesson.getId());
        assertTrue(billedNode.has("unitPrice"));
        assertEquals(20000, billedNode.path("unitPrice").asInt(), "优先 NORMAL 明细行单价快照");
        assertFalse(billedNode.path("unitPrice").isNull());

        JsonNode unbilledNode = lessonNode(data, unbilledLesson.getId());
        assertEquals(18000, unbilledNode.path("unitPrice").asInt(), "未计费取学生当前学科单价");

        JsonNode noPriceNode = lessonNode(data, noPriceLesson.getId());
        assertTrue(noPriceNode.path("unitPrice").isNull(), "无单价快照返回 null");

        // 今日课表与本月排课共用 WorkbenchLessonVO，同样带 unitPrice
        JsonNode overview = dataOf(getResult(teacher.getId(), "/api/workbench/overview"));
        boolean found = false;
        for (JsonNode node : overview.path("todayLessons")) {
            if (node.path("lessonId").asLong() == billedLesson.getId()) {
                assertEquals(20000, node.path("unitPrice").asInt());
                found = true;
            }
        }
        assertTrue(found);
        // 静默引用账单避免未使用告警（bill 变量本身用于 billId）
        assertEquals(1, billMapper.selectCount(new LambdaQueryWrapper<Bill>().eq(Bill::getId, billed.getId())));
    }
}
