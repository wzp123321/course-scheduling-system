package com.css.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 注册手机号/密码边界补测（api-contract §2.1）：手机号必须 11 位且以 1 开头，
 * 密码长度 8–20 的闭区间两端合法、越界 40001 且不落库。
 */
class AuthBoundaryTest extends AbstractApiTest {

    @Autowired
    private TeacherMapper teacherMapper;

    @Test
    void registerAcceptsPasswordLengthBoundariesAndRejectsIllegalPhoneAndPassword() throws Exception {
        // 密码恰好 8 位、恰好 20 位均合法，并可登录
        JsonNode minPassword = register("13912345671", "12345678");
        assertEquals(0, minPassword.get("code").asInt(), minPassword.toString());
        assertFalse(minPassword.at("/data/token").asText().isBlank());
        assertEquals(0, login("13912345671", "12345678").get("code").asInt());

        JsonNode maxPassword = register("13912345672", "12345678901234567890");
        assertEquals(0, maxPassword.get("code").asInt(), maxPassword.toString());
        assertFalse(maxPassword.at("/data/token").asText().isBlank());
        assertEquals(0, login("13912345672", "12345678901234567890").get("code").asInt());

        // 手机号边界/格式非法：10 位、12 位、非 1 开头、含字母
        for (String badPhone : List.of("1234567890", "139123456789", "23912345678", "1391234567a")) {
            JsonNode root = register(badPhone, "validpass1");
            assertEquals(40001, root.get("code").asInt(), "phone=" + badPhone + " → " + root);
            assertTrue(fieldErrors(root).contains("phone"), "应报 phone 字段错误: " + root);
        }

        // 密码边界/长度非法：7 位、21 位、空
        for (String badPassword : List.of("1234567", "a".repeat(21), "")) {
            JsonNode root = register("13912345673", badPassword);
            assertEquals(40001, root.get("code").asInt(), "password len=" + badPassword.length() + " → " + root);
            assertTrue(fieldErrors(root).contains("password"), "应报 password 字段错误: " + root);
        }

        // 非法参数不落库；仅成功注册的 2 个手机号存在
        assertEquals(1L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getPhone, "13912345671")));
        assertEquals(1L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getPhone, "13912345672")));
        assertEquals(0L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getPhone, "13912345673")));
        assertEquals(1L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, "13912345671")));
    }

    private JsonNode register(String phone, String password) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("password", password);
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode login(String phone, String password) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("password", password);
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<String> fieldErrors(JsonNode root) {
        List<String> fields = new ArrayList<>();
        for (JsonNode error : root.path("data").path("fieldErrors")) {
            fields.add(error.path("field").asText());
        }
        return fields;
    }
}
