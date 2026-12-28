package com.css.workbench;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.entity.Teacher;
import com.css.common.dict.entity.DictItem;
import com.css.common.dict.DictItemMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 公共字典只读契约、请假/暂停原因必填与来源快照。 */
class DictionaryAndReasonRulesApiTest extends WorkbenchTestSupport {

    @Autowired
    DictItemMapper dictItemMapper;
    @Autowired
    OperationLogMapper operationLogMapper;

    @Test
    void dictionariesAreGlobalOrderedAndIncludeDisabledItems() throws Exception {
        Teacher teacher = createTeacher("字典老师");
        JsonNode first = jsonOf(getResult(teacher.getId(), "/api/meta/dicts"));
        assertEquals(0, first.path("code").asInt());
        JsonNode grades = first.path("data").path("grade");
        JsonNode reasons = first.path("data").path("attendance_reason");
        assertEquals(12, grades.size());
        assertEquals(4, reasons.size());
        assertEquals("PRIMARY_1", grades.get(0).path("code").asText());
        assertEquals("一年级", grades.get(0).path("label").asText());
        assertEquals("SENIOR_3", grades.get(11).path("code").asText());
        assertEquals("高三", grades.get(11).path("label").asText());
        for (JsonNode item : reasons) {
            assertTrue(item.path("enabled").asBoolean());
            assertFalse(item.path("code").asText().isBlank());
            assertFalse(item.path("label").asText().isBlank());
        }
        // 停用项仍随公共字典返回，由前端只从 enabled 中产生可选项。
        dictItemMapper.update(null, new LambdaUpdateWrapper<DictItem>()
                .eq(DictItem::getDictType, "attendance_reason")
                .eq(DictItem::getItemCode, "WEATHER")
                .set(DictItem::getEnabled, false));
        JsonNode second = jsonOf(getResult(teacher.getId(), "/api/meta/dicts"));
        boolean foundDisabled = false;
        for (JsonNode item : second.path("data").path("attendance_reason")) {
            if ("WEATHER".equals(item.path("code").asText())) {
                foundDisabled = true;
                assertEquals("天气", item.path("label").asText());
                assertFalse(item.path("enabled").asBoolean());
            }
        }
        assertTrue(foundDisabled);
        // 既有固定枚举接口保持原样。
        JsonNode enums = jsonOf(getResult(teacher.getId(), "/api/meta/enums"));
        assertEquals(0, enums.path("code").asInt());
        assertTrue(enums.path("data").path("lessonStatus").size() > 0);
    }

    @Test
    void leaveAndPauseRequireValidReasonAndSnapshotToGeneratedRecords() throws Exception {
        Teacher teacher = createTeacher("原因老师");
        long chinese = subject("语文").getId();
        Student student = createStudent("原因学生");
        var course = createCourse(teacher.getId(), student.getId(), chinese);
        YearMonth month = DateTimeUtil.currentMonth();
        String monthText = MonthUtil.format(month);
        Lesson lesson = createLesson(teacher.getId(), course.getId(), "PENDING",
                DateTimeUtil.today(), false, java.time.LocalTime.of(9, 0), monthText);

        // 缺失 / 空白 / 超长 / 停用类目都返回 40001，并且不落任何修改。
        assertCode(40001, postJson(teacher.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"remark\":\"没有结构化原因\"}"));
        assertCode(40001, postJson(teacher.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"   \"}"));
        assertCode(40001, postJson(teacher.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"" + "长".repeat(501) + "\"}"));
        dictItemMapper.update(null, new LambdaUpdateWrapper<DictItem>()
                .eq(DictItem::getDictType, "attendance_reason")
                .eq(DictItem::getItemCode, "ILLNESS")
                .set(DictItem::getEnabled, false));
        assertCode(40001, postJson(teacher.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"发烧\"}"));
        assertEquals("PENDING", lessonMapper.selectById(lesson.getId()).getStatus());
        assertEquals(0L, operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getObjectId, lesson.getId()).eq(OperationLog::getObjectType, "LESSON")));

        JsonNode action = postJson(teacher.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"OTHER\",\"reasonDetail\":\"  临时安排  \",\"remark\":\"通用备注\"}");
        assertEquals(0, action.path("code").asInt(), action.toString());
        long deferredId = action.path("data").path("deferredLessonId").asLong();
        Lesson saved = lessonMapper.selectById(lesson.getId());
        assertEquals("LEAVE", saved.getStatus());
        OperationLog leaveLog = singleLog(lesson.getId(), "LESSON_LEAVE");
        assertEquals("OTHER", leaveLog.getReasonType());
        assertEquals("临时安排", leaveLog.getReasonDetail());
        assertEquals("通用备注", leaveLog.getRemark(), "通用备注与结构化原因相互独立");
        assertEquals(saved.getLessonDate(), lessonMapper.selectById(deferredId).getDeferredFromDate());

        Lesson next = createLesson(teacher.getId(), course.getId(), "PENDING",
                DateTimeUtil.today().plusDays(1), false, java.time.LocalTime.of(10, 0), monthText);
        assertCode(40001, postJson(teacher.getId(), "/api/students/" + student.getId() + "/pause",
                "{\"remark\":\"缺原因暂停\"}"));
        assertEquals("ACTIVE", studentMapper.selectById(student.getId()).getStatus());

        JsonNode paused = postJson(teacher.getId(), "/api/students/" + student.getId() + "/pause",
                "{\"reasonType\":\"FAMILY\",\"reasonDetail\":\"  家中有事  \",\"remark\":\"家长申请\"}");
        assertEquals(0, paused.path("code").asInt(), paused.toString());
        assertEquals("PAUSED", studentMapper.selectById(student.getId()).getStatus());
        OperationLog main = singleLogObject(student.getId(), "STUDENT", "STUDENT_PAUSE");
        assertEquals("FAMILY", main.getReasonType());
        assertEquals("家中有事", main.getReasonDetail());
        assertNotNull(main.getId());
        OperationLog pendingLog = singleLogObject(next.getId(), "LESSON", "LESSON_PAUSE_PENDING");
        assertEquals("FAMILY", pendingLog.getReasonType());
        assertEquals("家中有事", pendingLog.getReasonDetail());
        assertEquals(main.getId(), pendingLog.getReasonSourceLogId());
        assertTrue(lessonMapper.selectById(next.getId()).getPausedPending());
    }

    private JsonNode postJson(long teacherId, String path, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-workbench")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void assertCode(int expected, JsonNode root) {
        assertEquals(expected, root.path("code").asInt(), root.toString());
    }

    private OperationLog singleLog(long lessonId, String action) {
        return singleLogObject(lessonId, "LESSON", action);
    }

    private OperationLog singleLogObject(long objectId, String type, String action) {
        List<OperationLog> logs = operationLogMapper.selectList(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getObjectId, objectId).eq(OperationLog::getObjectType, type)
                .eq(OperationLog::getAction, action).orderByAsc(OperationLog::getId));
        assertEquals(1, logs.size(), "应有且仅有一条 " + action);
        return logs.get(0);
    }
}
