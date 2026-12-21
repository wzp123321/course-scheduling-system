package com.css.lesson;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.css.lesson.entity.Lesson;
import com.css.lesson.service.LessonQuery;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LessonQuery 口径纯单测（tasks 5.2 / backend-design §3.5.1）：
 * 活/死/有日期活/已上/未上状态集合，isXxx 判定，以及各查询构造方法拼出的条件。
 */
class LessonQueryTest {

    @BeforeAll
    static void initTableInfo() {
        // 纯 JUnit 不启动 Spring/MyBatis，手动初始化 Lesson 的 TableInfo 以支持 Lambda 列解析
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Lesson.class);
    }

    @Test
    void statusSetsMatchDesign() {
        assertEquals(List.of("PENDING", "COMPLETED", "PARTIAL", "DEFERRED_PENDING"), LessonQuery.LIVE);
        assertEquals(List.of("PENDING", "COMPLETED", "PARTIAL"), LessonQuery.DATED_ACTIVE);
        assertEquals(List.of("COMPLETED", "PARTIAL"), LessonQuery.TAUGHT);
        assertEquals(List.of("PENDING", "DEFERRED_PENDING"), LessonQuery.UNTAUGHT);
        assertEquals(List.of("DEFERRED_SCHEDULED", "RESCHEDULED", "LEAVE", "CANCELLED"), LessonQuery.DEAD);
    }

    @Test
    void liveAndDeadAreDisjointAndCoverAllEightStatuses() {
        List<String> all = List.of("PENDING", "COMPLETED", "PARTIAL", "DEFERRED_PENDING",
                "DEFERRED_SCHEDULED", "RESCHEDULED", "LEAVE", "CANCELLED");
        assertEquals(8, all.size());
        for (String status : all) {
            boolean live = LessonQuery.isLive(status);
            boolean dead = LessonQuery.isDead(status);
            assertTrue(live ^ dead, "状态必须且只能属于活/死之一: " + status);
        }
        for (String status : LessonQuery.LIVE) {
            assertTrue(LessonQuery.isLive(status));
            assertFalse(LessonQuery.isDead(status));
        }
        for (String status : LessonQuery.DEAD) {
            assertTrue(LessonQuery.isDead(status));
            assertFalse(LessonQuery.isLive(status));
        }
    }

    @Test
    void predicateHelpers() {
        assertTrue(LessonQuery.isLive("PENDING"));
        assertTrue(LessonQuery.isLive("DEFERRED_PENDING"));
        assertFalse(LessonQuery.isLive("LEAVE"));
        assertFalse(LessonQuery.isLive(null));
        assertFalse(LessonQuery.isLive("PAUSED_PENDING"));

        assertTrue(LessonQuery.isTaught("COMPLETED"));
        assertTrue(LessonQuery.isTaught("PARTIAL"));
        assertFalse(LessonQuery.isTaught("PENDING"));
        assertFalse(LessonQuery.isTaught("DEFERRED_PENDING"));
        assertFalse(LessonQuery.isTaught(null));

        assertTrue(LessonQuery.isDatedActive("PENDING"));
        assertTrue(LessonQuery.isDatedActive("COMPLETED"));
        assertTrue(LessonQuery.isDatedActive("PARTIAL"));
        assertFalse(LessonQuery.isDatedActive("DEFERRED_PENDING"));
        assertFalse(LessonQuery.isDatedActive("CANCELLED"));
        assertFalse(LessonQuery.isDatedActive(null));

        assertTrue(LessonQuery.isDead("CANCELLED"));
        assertFalse(LessonQuery.isDead("PARTIAL"));
        assertFalse(LessonQuery.isDead(null));
    }

    @Test
    void liveWrapperFiltersFourStatuses() {
        LambdaQueryWrapper<Lesson> wrapper = LessonQuery.live(new LambdaQueryWrapper<>());
        String sql = wrapper.getSqlSegment();
        assertTrue(sql.contains("status IN"), "应生成 status IN 条件: " + sql);
        assertEquals(4, wrapper.getParamNameValuePairs().size());
        assertTrue(wrapper.getParamNameValuePairs().values().containsAll(LessonQuery.LIVE));
    }

    @Test
    void deadWrapperFiltersFourStatuses() {
        LambdaQueryWrapper<Lesson> wrapper = LessonQuery.dead(new LambdaQueryWrapper<>());
        assertTrue(wrapper.getSqlSegment().contains("status IN"));
        assertEquals(4, wrapper.getParamNameValuePairs().size());
        assertTrue(wrapper.getParamNameValuePairs().values().containsAll(LessonQuery.DEAD));
    }

    @Test
    void datedActiveTaughtUntaughtWrappers() {
        LambdaQueryWrapper<Lesson> dated = LessonQuery.datedActive(new LambdaQueryWrapper<>());
        assertTrue(dated.getSqlSegment().contains("status IN"));
        assertEquals(3, dated.getParamNameValuePairs().size());
        assertTrue(dated.getParamNameValuePairs().values().containsAll(LessonQuery.DATED_ACTIVE));

        LambdaQueryWrapper<Lesson> taught = LessonQuery.taught(new LambdaQueryWrapper<>());
        assertTrue(taught.getSqlSegment().contains("status IN"));
        assertEquals(2, taught.getParamNameValuePairs().size());
        assertTrue(taught.getParamNameValuePairs().values().containsAll(LessonQuery.TAUGHT));

        LambdaQueryWrapper<Lesson> untaught = LessonQuery.untaught(new LambdaQueryWrapper<>());
        assertTrue(untaught.getSqlSegment().contains("status IN"));
        assertEquals(2, untaught.getParamNameValuePairs().size());
        assertTrue(untaught.getParamNameValuePairs().values().containsAll(LessonQuery.UNTAUGHT));
    }

    @Test
    void occupyingCellAndStudentOnDateAndByBillLive() {
        LocalDate date = LocalDate.of(2026, 12, 21);

        LambdaQueryWrapper<Lesson> cell = LessonQuery.occupyingCell(11L, date, 22L);
        String cellSql = cell.getSqlSegment();
        assertTrue(cellSql.contains("status IN"));
        assertTrue(cellSql.contains("teacher_id"));
        assertTrue(cellSql.contains("lesson_date"));
        assertTrue(cellSql.contains("slot_id"));
        assertEquals(6, cell.getParamNameValuePairs().size());
        assertTrue(cell.getParamNameValuePairs().values().containsAll(List.of(11L, date, 22L)));
        assertTrue(cell.getParamNameValuePairs().values().containsAll(LessonQuery.DATED_ACTIVE));

        LambdaQueryWrapper<Lesson> onDate = LessonQuery.studentOnDate(11L, 33L, date);
        String onDateSql = onDate.getSqlSegment();
        assertTrue(onDateSql.contains("status IN"));
        assertTrue(onDateSql.contains("teacher_id"));
        assertTrue(onDateSql.contains("student_id"));
        assertTrue(onDateSql.contains("lesson_date"));
        assertEquals(6, onDate.getParamNameValuePairs().size());
        assertTrue(onDate.getParamNameValuePairs().values().containsAll(List.of(11L, 33L, date)));

        LambdaQueryWrapper<Lesson> byBill = LessonQuery.byBillLive(44L);
        String byBillSql = byBill.getSqlSegment();
        assertTrue(byBillSql.contains("status IN"));
        assertTrue(byBillSql.contains("bill_id"));
        assertEquals(5, byBill.getParamNameValuePairs().size());
        assertTrue(byBill.getParamNameValuePairs().values().contains(44L));
        assertTrue(byBill.getParamNameValuePairs().values().containsAll(LessonQuery.LIVE));
    }
}
