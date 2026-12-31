package com.css.auth;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 引导已读标记接口测试（tasks.md 1.4 / api-contract.md §2.8）：
 * POST /api/teachers/me/guide-ack —— scene 三值各写各列、重复调用幂等（已有值不覆盖）、
 * 非法 scene 返回 40001、只写当前教师；同时校验注册响应内嵌 TeacherVO 携带三个可空字段。
 * 每个测试方法在事务内执行并回滚。
 */
@Transactional
class GuideAckApiTest extends AbstractApiTest {

    @Autowired
    private TeacherMapper teacherMapper;

    @Test
    void registerResponseCarriesThreeGuideFieldsAsNull() throws Exception {
        JsonNode teacher = register("13720000001", "password1", "钱老师", "南京").get("teacher");

        for (String field : new String[]{"adminChecklistDismissedAt", "workbenchGuideSeenAt", "miniappGuideSeenAt"}) {
            assertTrue(teacher.has(field), "注册响应 TeacherVO 缺字段: " + field);
            assertTrue(teacher.get(field).isNull(), "新注册教师该字段应为 null: " + field);
        }
        // 既有字段保持不变
        assertEquals("钱老师", teacher.get("name").asText());
        assertTrue(teacher.get("profileCompleted").asBoolean());
        assertFalse(teacher.get("lastLoginAt").isNull());
    }

    @Test
    void ackThreeScenesEachWriteOwnColumnAndReturnUpdatedTeacherVO() throws Exception {
        JsonNode reg = register("13720000002", "password1", "孙老师", "苏州");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        // ADMIN_CHECKLIST：只写 admin_checklist_dismissed_at
        JsonNode admin = ack(token, "ADMIN_CHECKLIST", null);
        String adminAt = admin.get("adminChecklistDismissedAt").asText();
        assertFalse(adminAt.isBlank());
        assertEquals(id, admin.get("id").asLong());
        assertTrue(admin.get("workbenchGuideSeenAt").isNull());
        assertTrue(admin.get("miniappGuideSeenAt").isNull());

        Teacher row1 = teacherMapper.selectById(id);
        assertNotNull(row1.getAdminChecklistDismissedAt());
        assertNull(row1.getWorkbenchGuideSeenAt());
        assertNull(row1.getMiniappGuideSeenAt());

        // WORKBENCH：只写 workbench_guide_seen_at，admin 原值不变
        JsonNode workbench = ack(token, "WORKBENCH", null);
        String workbenchAt = workbench.get("workbenchGuideSeenAt").asText();
        assertFalse(workbenchAt.isBlank());
        assertEquals(adminAt, workbench.get("adminChecklistDismissedAt").asText());
        assertTrue(workbench.get("miniappGuideSeenAt").isNull());

        Teacher row2 = teacherMapper.selectById(id);
        assertEquals(row1.getAdminChecklistDismissedAt(), row2.getAdminChecklistDismissedAt());
        assertNotNull(row2.getWorkbenchGuideSeenAt());
        assertNull(row2.getMiniappGuideSeenAt());

        // MINIAPP：只写 miniapp_guide_seen_at，前两列原值不变
        JsonNode miniapp = ack(token, "MINIAPP", null);
        assertFalse(miniapp.get("miniappGuideSeenAt").asText().isBlank());
        assertEquals(adminAt, miniapp.get("adminChecklistDismissedAt").asText());
        assertEquals(workbenchAt, miniapp.get("workbenchGuideSeenAt").asText());

        Teacher row3 = teacherMapper.selectById(id);
        assertNotNull(row3.getMiniappGuideSeenAt());
        assertEquals(row2.getAdminChecklistDismissedAt(), row3.getAdminChecklistDismissedAt());
        assertEquals(row2.getWorkbenchGuideSeenAt(), row3.getWorkbenchGuideSeenAt());
    }

    @Test
    void repeatedAckIsIdempotentAndNeverOverwritesExistingTimestamp() throws Exception {
        JsonNode reg = register("13720000003", "password1", "李老师", "无锡");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        // 首次 ack 写入当前时间；重复调用返回值与库内值均不变
        JsonNode first = ack(token, "WORKBENCH", null);
        String firstAt = first.get("workbenchGuideSeenAt").asText();
        LocalDateTime stored = teacherMapper.selectById(id).getWorkbenchGuideSeenAt();
        assertNotNull(stored);

        JsonNode second = ack(token, "WORKBENCH", null);
        assertEquals(firstAt, second.get("workbenchGuideSeenAt").asText());
        assertEquals(stored, teacherMapper.selectById(id).getWorkbenchGuideSeenAt());

        // 已有值不覆盖（确定性验证）：把库内值回拨到固定历史时间，再 ack 仍保持该历史值
        LocalDateTime historical = LocalDateTime.of(2020, 1, 2, 8, 30, 0);
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, id)
                .set(Teacher::getWorkbenchGuideSeenAt, historical));

        JsonNode third = ack(token, "WORKBENCH", null);
        assertEquals("2020-01-02 08:30:00", third.get("workbenchGuideSeenAt").asText());
        Teacher after = teacherMapper.selectById(id);
        assertEquals(historical, after.getWorkbenchGuideSeenAt());
        // 其他两列未被顺带写入
        assertNull(after.getAdminChecklistDismissedAt());
        assertNull(after.getMiniappGuideSeenAt());
    }

    @Test
    void invalidSceneReturns40001WithFieldErrorsAndWritesNothing() throws Exception {
        JsonNode reg = register("13720000004", "password1", "周老师", "常州");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        // 非法 scene → 40001 + fieldErrors(scene)
        MvcResult unknown = mockMvc.perform(post("/api/teachers/me/guide-ack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scene\":\"UNKNOWN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("scene")))
                .andReturn();
        Map<String, List<String>> errors = fieldErrors(readRoot(unknown));
        assertTrue(errors.get("scene").get(0).contains("scene"));

        // 缺失 scene 同样 40001
        mockMvc.perform(post("/api/teachers/me/guide-ack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("scene")));

        // 缺少 X-Source-Client → 40003
        mockMvc.perform(post("/api/teachers/me/guide-ack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scene\":\"MINIAPP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        // 上述失败请求均未落库
        Teacher row = teacherMapper.selectById(id);
        assertNull(row.getAdminChecklistDismissedAt());
        assertNull(row.getWorkbenchGuideSeenAt());
        assertNull(row.getMiniappGuideSeenAt());
    }

    @Test
    void ackOnlyWritesCurrentTeacherAndIgnoresBodyTeacherId() throws Exception {
        JsonNode regA = register("13720000005", "password1", "甲老师", "扬州");
        JsonNode regB = register("13720000006", "password1", "乙老师", "镇江");
        String tokenA = regA.get("token").asText();
        long idA = regA.get("teacher").get("id").asLong();
        long idB = regB.get("teacher").get("id").asLong();

        // 请求体夹带其他教师 ID 必须被忽略，只写当前令牌对应教师
        JsonNode updated = ack(tokenA, "ADMIN_CHECKLIST", idB);
        assertEquals(idA, updated.get("id").asLong());
        assertFalse(updated.get("adminChecklistDismissedAt").asText().isBlank());

        Teacher rowA = teacherMapper.selectById(idA);
        assertNotNull(rowA.getAdminChecklistDismissedAt());

        Teacher rowB = teacherMapper.selectById(idB);
        assertNull(rowB.getAdminChecklistDismissedAt());
        assertNull(rowB.getWorkbenchGuideSeenAt());
        assertNull(rowB.getMiniappGuideSeenAt());
    }

    // ------------------------------------------------------------------ 辅助

    private JsonNode register(String phone, String password, String name, String city) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("password", password);
        body.put("name", name);
        body.put("city", city);
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return readRoot(result).get("data");
    }

    private JsonNode ack(String token, String scene, Long bodyTeacherId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scene", scene);
        if (bodyTeacherId != null) {
            body.put("teacherId", bodyTeacherId);
        }
        MvcResult result = mockMvc.perform(post("/api/teachers/me/guide-ack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andReturn();
        return readRoot(result).get("data");
    }

    private JsonNode readRoot(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Map<String, List<String>> fieldErrors(JsonNode root) {
        Map<String, List<String>> mapped = new LinkedHashMap<>();
        for (JsonNode error : root.path("data").path("fieldErrors")) {
            mapped.computeIfAbsent(error.path("field").asText(), key -> new ArrayList<>())
                    .add(error.path("message").asText());
        }
        return mapped;
    }
}
