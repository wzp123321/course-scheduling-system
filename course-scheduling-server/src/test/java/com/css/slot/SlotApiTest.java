package com.css.slot;

import com.css.auth.mapper.TeacherMapper;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.support.AbstractApiTest;
import com.css.support.TestAuthFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 时段模板接口集成测试（tasks 3.4）：CRUD、plannedMinutes、sortOrder 递增、排序重排与非法入参、
 * 跨教师隔离、删除/修改后已生成课次快照不变。
 */
@Transactional
class SlotApiTest extends AbstractApiTest {

    private static final long TEACHER_A = 201L;
    private static final long TEACHER_B = 202L;

    @Autowired
    private SlotMapper slotMapper;

    @Autowired
    private LessonMapper lessonMapper;

    @Autowired
    private TeacherMapper teacherMapper;

    private String bearer(long teacherId) {
        TestAuthFixtures.ensureTeacher(teacherMapper, teacherId);
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1390000" + teacherId);
    }

    private byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode dataOf(MvcResult result) throws Exception {
        return jsonOf(result).get("data");
    }

    private MvcResult performPost(long teacherId, String json) throws Exception {
        return mockMvc.perform(post("/api/slots/create")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(utf8(json)))
                .andExpect(status().isOk())
                .andReturn();
    }

    private MvcResult performPut(long teacherId, String path, String json) throws Exception {
        return mockMvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(utf8(json)))
                .andExpect(status().isOk())
                .andReturn();
    }

    private MvcResult performDelete(long teacherId, String path) throws Exception {
        return mockMvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private MvcResult putSort(long teacherId, String slotIdsJson) throws Exception {
        return performPut(teacherId, "/api/slots/sort", "{\"slotIds\":" + slotIdsJson + "}");
    }

    private JsonNode getSlots(long teacherId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/slots").header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return dataOf(result);
    }

    private JsonNode createSlot(long teacherId, String name, String start, String end) throws Exception {
        String json = "{\"name\":\"" + name + "\",\"startTime\":\"" + start + "\",\"endTime\":\"" + end + "\"}";
        MvcResult result = performPost(teacherId, json);
        assertEquals(0, jsonOf(result).get("code").asInt(), "创建时段应成功: " + name);
        return dataOf(result);
    }

    private List<String> errorFields(MvcResult result) throws Exception {
        JsonNode errors = jsonOf(result).path("data").path("fieldErrors");
        List<String> fields = new ArrayList<>();
        for (JsonNode error : errors) {
            fields.add(error.path("field").asText());
        }
        return fields;
    }

    private List<Long> ids(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : array) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private List<Integer> sortOrders(JsonNode array) {
        List<Integer> orders = new ArrayList<>();
        for (JsonNode node : array) {
            orders.add(node.get("sortOrder").asInt());
        }
        return orders;
    }

    private List<Integer> plannedMinutes(JsonNode array) {
        List<Integer> minutes = new ArrayList<>();
        for (JsonNode node : array) {
            minutes.add(node.get("plannedMinutes").asInt());
        }
        return minutes;
    }

    private long insertSlotDirect(long teacherId, String name, LocalTime start, LocalTime end, int sortOrder) {
        Slot slot = new Slot();
        slot.setTeacherId(teacherId);
        slot.setName(name);
        slot.setStartTime(start);
        slot.setEndTime(end);
        slot.setSortOrder(sortOrder);
        slotMapper.insert(slot);
        assertNotNull(slot.getId());
        return slot.getId();
    }

    private void assertLessonSnapshot(Lesson lesson, long slotId, String slotName,
                                      LocalTime start, LocalTime end, int planned) {
        assertNotNull(lesson, "课次应仍存在");
        assertEquals(Long.valueOf(slotId), lesson.getSlotId());
        assertEquals(slotName, lesson.getSlotName());
        assertEquals(start, lesson.getSlotStart());
        assertEquals(end, lesson.getSlotEnd());
        assertEquals(Integer.valueOf(planned), lesson.getPlannedMinutes());
    }

    @Test
    void crudFlowDerivesPlannedMinutesAndIncrementsSortOrder() throws Exception {
        JsonNode empty = getSlots(TEACHER_A);
        assertEquals(0, empty.size());

        // 新增：plan 由起止推导，sortOrder 从 1 递增
        JsonNode first = createSlot(TEACHER_A, "上午", "09:00", "10:30");
        long firstId = first.get("id").asLong();
        assertTrue(firstId > 0);
        assertEquals("上午", first.get("name").asText());
        assertEquals("09:00", first.get("startTime").asText());
        assertEquals("10:30", first.get("endTime").asText());
        assertEquals(90, first.get("plannedMinutes").asInt());
        assertEquals(1, first.get("sortOrder").asInt());

        JsonNode second = createSlot(TEACHER_A, "晚上", "19:00", "20:00");
        long secondId = second.get("id").asLong();
        assertEquals(60, second.get("plannedMinutes").asInt());
        assertEquals(2, second.get("sortOrder").asInt());

        JsonNode third = createSlot(TEACHER_A, "清晨", "06:15", "07:00");
        long thirdId = third.get("id").asLong();
        assertEquals(45, third.get("plannedMinutes").asInt());
        assertEquals(3, third.get("sortOrder").asInt());

        // 列表：sortOrder ASC, id ASC
        JsonNode list = getSlots(TEACHER_A);
        assertEquals(List.of(firstId, secondId, thirdId), ids(list));
        assertEquals(List.of(1, 2, 3), sortOrders(list));
        assertEquals(List.of("上午", "晚上", "清晨"), List.of(
                list.get(0).get("name").asText(),
                list.get(1).get("name").asText(),
                list.get(2).get("name").asText()));

        // 编辑：全量覆盖 name/start/end，plannedMinutes 重算，sortOrder 不变
        MvcResult updateRes = performPut(TEACHER_A, "/api/slots/" + firstId,
                "{\"name\":\"上午改\",\"startTime\":\"08:00\",\"endTime\":\"09:45\"}");
        assertEquals(0, jsonOf(updateRes).get("code").asInt());
        JsonNode updated = dataOf(updateRes);
        assertEquals(firstId, updated.get("id").asLong());
        assertEquals("上午改", updated.get("name").asText());
        assertEquals("08:00", updated.get("startTime").asText());
        assertEquals("09:45", updated.get("endTime").asText());
        assertEquals(105, updated.get("plannedMinutes").asInt());
        assertEquals(1, updated.get("sortOrder").asInt());

        // 删除：data 为 null，其他模板不重排
        MvcResult deleteRes = performDelete(TEACHER_A, "/api/slots/" + secondId + "/delete");
        assertEquals(0, jsonOf(deleteRes).get("code").asInt());
        assertTrue(dataOf(deleteRes).isNull());
        assertNull(slotMapper.selectById(secondId));

        JsonNode afterDelete = getSlots(TEACHER_A);
        assertEquals(List.of(firstId, thirdId), ids(afterDelete));
        assertEquals(List.of(1, 3), sortOrders(afterDelete));
        assertEquals("上午改", afterDelete.get(0).get("name").asText());
        assertEquals(105, afterDelete.get(0).get("plannedMinutes").asInt());

        // 再删同一 ID → 40401
        MvcResult deleteAgain = performDelete(TEACHER_A, "/api/slots/" + secondId + "/delete");
        assertEquals(40401, jsonOf(deleteAgain).get("code").asInt());
    }

    @Test
    void listOrdersBySortOrderThenIdAscending() throws Exception {
        long late1 = insertSlotDirect(TEACHER_A, "并列甲", LocalTime.of(10, 0), LocalTime.of(11, 0), 5);
        long late2 = insertSlotDirect(TEACHER_A, "并列乙", LocalTime.of(11, 0), LocalTime.of(12, 30), 5);
        long first = insertSlotDirect(TEACHER_A, "最前", LocalTime.of(7, 30), LocalTime.of(8, 0), 2);

        JsonNode list = getSlots(TEACHER_A);
        assertEquals(List.of(first, late1, late2), ids(list));
        assertEquals(List.of(2, 5, 5), sortOrders(list));
        assertEquals(List.of(30, 60, 90), plannedMinutes(list));
    }

    @Test
    void createAndUpdateRejectInvalidNameTimeRangeAndTimeFormat() throws Exception {
        // startTime > endTime → 40001
        MvcResult reversed = performPost(TEACHER_A,
                "{\"name\":\"上午\",\"startTime\":\"10:00\",\"endTime\":\"09:00\"}");
        assertEquals(40001, jsonOf(reversed).get("code").asInt());
        assertTrue(errorFields(reversed).contains("endTime"));

        // startTime == endTime → 40001
        MvcResult equal = performPost(TEACHER_A,
                "{\"name\":\"上午\",\"startTime\":\"09:00\",\"endTime\":\"09:00\"}");
        assertEquals(40001, jsonOf(equal).get("code").asInt());

        // name 超长（11 字符）→ 40001；name 缺失/空串由另一用例覆盖
        MvcResult longName = performPost(TEACHER_A,
                "{\"name\":\"一二三四五六七八九十甲\",\"startTime\":\"09:00\",\"endTime\":\"10:00\"}");
        assertEquals(40001, jsonOf(longName).get("code").asInt());
        assertTrue(errorFields(longName).contains("name"));

        // 开始/结束时间缺失 → 40001 且两个字段均报错
        MvcResult missingTimes = performPost(TEACHER_A, "{\"name\":\"上午\"}");
        assertEquals(40001, jsonOf(missingTimes).get("code").asInt());
        List<String> timeFields = errorFields(missingTimes);
        assertTrue(timeFields.contains("startTime"), "缺少 startTime 应报字段错误");
        assertTrue(timeFields.contains("endTime"), "缺少 endTime 应报字段错误");

        // 时刻格式非法 → 40002（api-contract.md §1.2）
        MvcResult badHour = performPost(TEACHER_A,
                "{\"name\":\"上午\",\"startTime\":\"9:00\",\"endTime\":\"10:00\"}");
        assertEquals(40002, jsonOf(badHour).get("code").asInt());
        MvcResult badEnd = performPost(TEACHER_A,
                "{\"name\":\"上午\",\"startTime\":\"09:00\",\"endTime\":\"25:00\"}");
        assertEquals(40002, jsonOf(badEnd).get("code").asInt());

        // 边界：name 恰好 10 个字符、23:00–23:59 可创建
        JsonNode boundary = createSlot(TEACHER_A, "一二三四五六七八九十", "23:00", "23:59");
        long id = boundary.get("id").asLong();
        assertEquals(10, boundary.get("name").asText().length());
        assertEquals(59, boundary.get("plannedMinutes").asInt());

        // 编辑：起止倒置 / name 超长 → 40001；不存在 → 40401
        MvcResult badUpdateRange = performPut(TEACHER_A, "/api/slots/" + id,
                "{\"name\":\"上午\",\"startTime\":\"12:00\",\"endTime\":\"11:00\"}");
        assertEquals(40001, jsonOf(badUpdateRange).get("code").asInt());

        MvcResult badUpdateName = performPut(TEACHER_A, "/api/slots/" + id,
                "{\"name\":\"一二三四五六七八九十甲\",\"startTime\":\"09:00\",\"endTime\":\"10:00\"}");
        assertEquals(40001, jsonOf(badUpdateName).get("code").asInt());

        MvcResult badUpdateMissing = performPut(TEACHER_A, "/api/slots/999999",
                "{\"name\":\"上午\",\"startTime\":\"09:00\",\"endTime\":\"10:00\"}");
        assertEquals(40401, jsonOf(badUpdateMissing).get("code").asInt());

        // 失败请求不改数据
        JsonNode list = getSlots(TEACHER_A);
        assertEquals(1, list.size());
        assertEquals("一二三四五六七八九十", list.get(0).get("name").asText());
        assertEquals("23:00", list.get(0).get("startTime").asText());
        assertEquals("23:59", list.get(0).get("endTime").asText());
        assertEquals(59, list.get(0).get("plannedMinutes").asInt());
    }

    @Test
    void nameIsOptionalAndDerivedFromStartEndTime() throws Exception {
        JsonNode created = dataOf(performPost(TEACHER_A,
                "{\"startTime\":\"09:00\",\"endTime\":\"10:30\"}"));
        assertEquals("09:00-10:30", created.get("name").asText());
        assertEquals(90, created.get("plannedMinutes").asInt());

        JsonNode updated = dataOf(performPut(TEACHER_A, "/api/slots/" + created.get("id").asLong(),
                "{\"startTime\":\"14:00\",\"endTime\":\"15:15\"}"));
        assertEquals("14:00-15:15", updated.get("name").asText());
        assertEquals(75, updated.get("plannedMinutes").asInt());

        JsonNode emptyNamed = dataOf(performPost(TEACHER_A,
                "{\"name\":\"\",\"startTime\":\"18:00\",\"endTime\":\"19:00\"}"));
        assertEquals("18:00-19:00", emptyNamed.get("name").asText());

        // 传入非空 name 仍保留（助手/历史调用方兼容）
        JsonNode named = dataOf(performPost(TEACHER_A,
                "{\"name\":\"晚上\",\"startTime\":\"20:00\",\"endTime\":\"21:00\"}"));
        assertEquals("晚上", named.get("name").asText());
    }

    @Test
    void sortRewritesSortOrderAndRejectsNonPermutationInputs() throws Exception {
        long id1 = createSlot(TEACHER_A, "上午", "09:00", "10:00").get("id").asLong();
        long id2 = createSlot(TEACHER_A, "下午", "14:00", "15:00").get("id").asLong();
        long id3 = createSlot(TEACHER_A, "晚上", "19:00", "20:00").get("id").asLong();
        long otherId = createSlot(TEACHER_B, "他人时段", "08:00", "09:00").get("id").asLong();

        // 合法重排：[id3, id1, id2] → sortOrder 1..3
        MvcResult sortedRes = putSort(TEACHER_A, "[" + id3 + "," + id1 + "," + id2 + "]");
        assertEquals(0, jsonOf(sortedRes).get("code").asInt());
        JsonNode sorted = dataOf(sortedRes);
        assertEquals(List.of(id3, id1, id2), ids(sorted));
        assertEquals(List.of(1, 2, 3), sortOrders(sorted));

        JsonNode listAfterSort = getSlots(TEACHER_A);
        assertEquals(List.of(id3, id1, id2), ids(listAfterSort));
        assertEquals(List.of(1, 2, 3), sortOrders(listAfterSort));

        // 再次重排：[id2, id3, id1]
        MvcResult resorted = putSort(TEACHER_A, "[" + id2 + "," + id3 + "," + id1 + "]");
        assertEquals(0, jsonOf(resorted).get("code").asInt());
        assertEquals(List.of(id2, id3, id1), ids(dataOf(resorted)));
        JsonNode listAfterResort = getSlots(TEACHER_A);
        assertEquals(List.of(id2, id3, id1), ids(listAfterResort));
        assertEquals(List.of(1, 2, 3), sortOrders(listAfterResort));

        // 非法输入一律 40001：空 / null / 缺失 / 多余（含他人）/ 重复 / 不存在 / null 元素
        String[] badSlotIds = {
                "[]",
                "null",
                "[" + id2 + "," + id3 + "]",                            // 缺失 id1
                "[" + id2 + "," + id3 + "," + id1 + "," + otherId + "]", // 多余（他人 ID）
                "[" + id2 + "," + id3 + "," + otherId + "]",              // 非本人 ID 顶替
                "[" + id2 + "," + id2 + "," + id3 + "]",                  // 重复
                "[" + id2 + "," + id3 + ",999999]",                       // 不存在
                "[" + id2 + ",null," + id3 + "]"                          // 空元素
        };
        for (String bad : badSlotIds) {
            MvcResult res = putSort(TEACHER_A, bad);
            assertEquals(40001, jsonOf(res).get("code").asInt(), "slotIds=" + bad);
        }

        // 请求体缺 slotIds 字段 → 40001
        MvcResult missingField = performPut(TEACHER_A, "/api/slots/sort", "{}");
        assertEquals(40001, jsonOf(missingField).get("code").asInt());

        // 失败后顺序保持 [id2, id3, id1] 不变
        JsonNode unchanged = getSlots(TEACHER_A);
        assertEquals(List.of(id2, id3, id1), ids(unchanged));
        assertEquals(List.of(1, 2, 3), sortOrders(unchanged));

        // 教师 B 的排序只能使用自己的全部时段；尝试混入 A 的 ID → 40001
        MvcResult bBad = putSort(TEACHER_B, "[" + id2 + ",954321]");
        assertEquals(40001, jsonOf(bBad).get("code").asInt());
        JsonNode otherList = getSlots(TEACHER_B);
        assertEquals(List.of(otherId), ids(otherList));
        assertEquals(List.of(1), sortOrders(otherList));
    }

    @Test
    void crossTeacherIsolationReturns40401WithoutLeakingExistence() throws Exception {
        long slotA = createSlot(TEACHER_A, "A 的上午", "09:00", "10:30").get("id").asLong();
        long slotB = createSlot(TEACHER_B, "B 的晚上", "19:00", "20:30").get("id").asLong();

        // 列表隔离：各自只看到自己的时段
        assertEquals(List.of(slotA), ids(getSlots(TEACHER_A)));
        assertEquals(List.of(slotB), ids(getSlots(TEACHER_B)));

        // B 改 A 的时段 → 40401，与不存在的 ID 返回完全一致（不泄露存在性）
        MvcResult crossUpdate = performPut(TEACHER_B, "/api/slots/" + slotA,
                "{\"name\":\"篡改\",\"startTime\":\"08:00\",\"endTime\":\"09:00\"}");
        MvcResult missingUpdate = performPut(TEACHER_B, "/api/slots/999999",
                "{\"name\":\"篡改\",\"startTime\":\"08:00\",\"endTime\":\"09:00\"}");
        assertEquals(40401, jsonOf(crossUpdate).get("code").asInt());
        assertEquals(40401, jsonOf(missingUpdate).get("code").asInt());
        assertEquals(jsonOf(missingUpdate).get("message").asText(), jsonOf(crossUpdate).get("message").asText());

        // B 删 A 的时段 → 40401；与删除不存在 ID 返回一致
        MvcResult crossDelete = performDelete(TEACHER_B, "/api/slots/" + slotA + "/delete");
        MvcResult missingDelete = performDelete(TEACHER_B, "/api/slots/999999/delete");
        assertEquals(40401, jsonOf(crossDelete).get("code").asInt());
        assertEquals(40401, jsonOf(missingDelete).get("code").asInt());
        assertEquals(jsonOf(missingDelete).get("message").asText(), jsonOf(crossDelete).get("message").asText());

        // A 改/删 B 的时段同样 40401
        MvcResult aUpdateB = performPut(TEACHER_A, "/api/slots/" + slotB,
                "{\"name\":\"越权\",\"startTime\":\"08:00\",\"endTime\":\"09:00\"}");
        assertEquals(40401, jsonOf(aUpdateB).get("code").asInt());
        MvcResult aDeleteB = performDelete(TEACHER_A, "/api/slots/" + slotB + "/delete");
        assertEquals(40401, jsonOf(aDeleteB).get("code").asInt());

        // A 的时段保持原样，B 的时段也保持原样
        JsonNode listA = getSlots(TEACHER_A);
        assertEquals(1, listA.size());
        assertEquals("A 的上午", listA.get(0).get("name").asText());
        assertEquals("09:00", listA.get(0).get("startTime").asText());
        assertEquals("10:30", listA.get(0).get("endTime").asText());
        assertEquals(90, listA.get(0).get("plannedMinutes").asInt());

        JsonNode listB = getSlots(TEACHER_B);
        assertEquals(1, listB.size());
        assertEquals(slotB, listB.get(0).get("id").asLong());
        assertEquals("B 的晚上", listB.get(0).get("name").asText());
    }

    @Test
    void slotEndpointsRequireJwtAndSourceClientForWrites() throws Exception {
        mockMvc.perform(post("/api/slots").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        mockMvc.perform(post("/api/slots/create")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(utf8("{\"name\":\"上午\",\"startTime\":\"09:00\",\"endTime\":\"10:00\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        mockMvc.perform(post("/api/slots/1")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
    }

    @Test
    void editingAndDeletingSlotDoesNotChangeExistingLessonSnapshot() throws Exception {
        JsonNode created = createSlot(TEACHER_A, "晚一", "19:00", "20:30");
        long slotId = created.get("id").asLong();
        assertEquals(90, created.get("plannedMinutes").asInt());

        // 直接用 LessonMapper 造一条已排课次（模拟排课生成的快照）
        Lesson lesson = new Lesson();
        lesson.setTeacherId(TEACHER_A);
        lesson.setStudentId(301L);
        lesson.setCourseId(401L);
        lesson.setLessonDate(LocalDate.of(2027, 1, 5));
        lesson.setSlotId(slotId);
        lesson.setSlotName("晚一");
        lesson.setSlotStart(LocalTime.of(19, 0));
        lesson.setSlotEnd(LocalTime.of(20, 30));
        lesson.setPlannedMinutes(90);
        lesson.setShortMinutes(0);
        lesson.setStatus("PENDING");
        lesson.setOriginType("NEW");
        lesson.setPausedPending(false);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth("2027-01");
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        long lessonId = lesson.getId();
        assertNotNull(lessonId);

        // 修改模板：名称/起止/计划时长全部变化
        MvcResult updateRes = performPut(TEACHER_A, "/api/slots/" + slotId,
                "{\"name\":\"晚二\",\"startTime\":\"18:00\",\"endTime\":\"20:00\"}");
        assertEquals(0, jsonOf(updateRes).get("code").asInt());
        assertEquals(120, dataOf(updateRes).get("plannedMinutes").asInt());

        // 已生成课次快照不变
        assertLessonSnapshot(lessonMapper.selectById(lessonId), slotId,
                "晚一", LocalTime.of(19, 0), LocalTime.of(20, 30), 90);

        // 删除模板：课次保留原快照与 slot_id，状态不变
        MvcResult deleteRes = performDelete(TEACHER_A, "/api/slots/" + slotId + "/delete");
        assertEquals(0, jsonOf(deleteRes).get("code").asInt());
        assertNull(slotMapper.selectById(slotId), "模板应已删除");

        Lesson afterDelete = lessonMapper.selectById(lessonId);
        assertLessonSnapshot(afterDelete, slotId,
                "晚一", LocalTime.of(19, 0), LocalTime.of(20, 30), 90);
        assertEquals("PENDING", afterDelete.getStatus());
    }
}
