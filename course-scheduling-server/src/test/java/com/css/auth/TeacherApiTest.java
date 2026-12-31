package com.css.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 教师画像与改密接口集成测试（tasks.md 2.2；api-contract.md §2.3–§2.5）：
 * GET /api/teachers/me、PUT /api/teachers/me（首次登录标记保存后清除、只改本人）、
 * PUT /api/teachers/me/password（原密码错误 40103、新旧相同 40001、成功后新密码可登录）。
 */
class TeacherApiTest extends AbstractApiTest {

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    // ------------------------------------------------------------------ GET /me

    @Test
    void getMeWithTokenReturnsCurrentTeacher() throws Exception {
        JsonNode reg = registerAndGetData("13910000001", "password1", "钱老师", "南京");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.phone").value("13910000001"))
                .andExpect(jsonPath("$.data.name").value("钱老师"))
                .andExpect(jsonPath("$.data.city").value("南京"))
                .andExpect(jsonPath("$.data.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.lastLoginAt").isNotEmpty())
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty());
    }

    // ------------------------------------------------------------------ PUT /me

    @Test
    void updateProfileClearsFirstLoginFlagAndOnlyModifiesCurrentTeacher() throws Exception {
        JsonNode reg = registerAndGetData("13910000002", "password1", null, null);
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();
        assertFalse(reg.get("teacher").get("profileCompleted").asBoolean(), "未填画像：首次登录标记应为未完善");

        JsonNode other = registerAndGetData("13910000003", "password1", "其他老师", "苏州");
        long otherId = other.get("teacher").get("id").asLong();

        // 请求体夹带 teacherId 必须被忽略，只改令牌对应教师
        mockMvc.perform(post("/api/teachers/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"周老师\",\"city\":\"武汉\",\"teacherId\":" + otherId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.phone").value("13910000002"))
                .andExpect(jsonPath("$.data.name").value("周老师"))
                .andExpect(jsonPath("$.data.city").value("武汉"))
                .andExpect(jsonPath("$.data.profileCompleted").value(true));

        Teacher saved = teacherMapper.selectById(id);
        assertEquals("周老师", saved.getName());
        assertEquals("武汉", saved.getCity());
        assertTrue(saved.getProfileCompleted());

        // 另一个人未被改动
        Teacher untouched = teacherMapper.selectById(otherId);
        assertEquals("其他老师", untouched.getName());
        assertEquals("苏州", untouched.getCity());

        // 再次查询：标记已清除（持久化）
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.name").value("周老师"))
                .andExpect(jsonPath("$.data.city").value("武汉"))
                .andExpect(jsonPath("$.data.profileCompleted").value(true));
    }

    @Test
    void updateProfileInvalidParamsReturns40001WithFieldErrors() throws Exception {
        JsonNode reg = registerAndGetData("13910000004", "password1", null, null);
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        // name 为空串 + city 超长
        MvcResult blankName = mockMvc.perform(post("/api/teachers/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"city\":\"" + "城".repeat(21) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("name", "city")))
                .andReturn();
        Map<String, List<String>> errors = fieldErrors(readRoot(blankName));
        assertTrue(errors.get("name").contains("姓名不能为空"));
        assertTrue(errors.get("city").contains("城市不能超过 20 个字符"));

        // 缺少 city
        mockMvc.perform(post("/api/teachers/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"周老师\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("city")));

        // 全空白姓名（@NotBlank 拦截）
        mockMvc.perform(post("/api/teachers/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \",\"city\":\"武汉\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("name")));

        // 缺少 X-Source-Client → 40003
        mockMvc.perform(post("/api/teachers/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"周老师\",\"city\":\"武汉\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        // 上述失败请求均未落库，首次登录标记保持未完善
        Teacher saved = teacherMapper.selectById(id);
        assertEquals("", saved.getName());
        assertEquals("", saved.getCity());
        assertFalse(saved.getProfileCompleted());
    }

    // ------------------------------------------------------------------ PUT /me/password

    @Test
    void changePasswordWithWrongOldPasswordReturns40103() throws Exception {
        String phone = "13910000005";
        JsonNode reg = registerAndGetData(phone, "password1", "吴老师", "广州");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();
        String beforeHash = teacherMapper.selectById(id).getPasswordHash();

        mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"wrongold1\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40103))
                .andExpect(jsonPath("$.message").value("原密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist());

        // 密码未被修改：旧密码仍可登录，新密码不可登录
        assertEquals(beforeHash, teacherMapper.selectById(id).getPasswordHash());
        loginOk(phone, "password1");
        loginFails(phone, "newpass123");
    }

    @Test
    void changePasswordWithWrongOldAndSameNewReturnsOldPasswordWrong() throws Exception {
        String phone = "13910000009";
        JsonNode reg = registerAndGetData(phone, "password1", "褚老师", "杭州");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();
        String beforeHash = teacherMapper.selectById(id).getPasswordHash();

        // 旧密码错误且新旧完全相同：必须先报旧密码错误（40103），不能被“新旧相同”抢先成 40001
        mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"wrongold1\",\"newPassword\":\"wrongold1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40103))
                .andExpect(jsonPath("$.message").value("原密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist());

        assertEquals(beforeHash, teacherMapper.selectById(id).getPasswordHash());
        loginOk(phone, "password1");
    }

    @Test
    void changePasswordWithSameNewPasswordReturns40001() throws Exception {
        String phone = "13910000006";
        JsonNode reg = registerAndGetData(phone, "password1", "郑老师", "深圳");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();
        String beforeHash = teacherMapper.selectById(id).getPasswordHash();

        MvcResult result = mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"password1\",\"newPassword\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("newPassword")))
                .andReturn();

        Map<String, List<String>> errors = fieldErrors(readRoot(result));
        assertTrue(errors.get("newPassword").contains("新密码不能与原密码相同"));
        assertEquals(beforeHash, teacherMapper.selectById(id).getPasswordHash());
        loginOk(phone, "password1");
    }

    @Test
    void changePasswordInvalidParamsReturns40001WithFieldErrors() throws Exception {
        String phone = "13910000007";
        JsonNode reg = registerAndGetData(phone, "password1", "冯老师", "西安");
        String token = reg.get("token").asText();

        // 旧密码为空 + 新密码过短
        MvcResult result = mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"\",\"newPassword\":\"short\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("oldPassword", "newPassword")))
                .andReturn();
        Map<String, List<String>> errors = fieldErrors(readRoot(result));
        assertTrue(errors.get("oldPassword").contains("原密码不能为空"));
        assertTrue(errors.get("newPassword").contains("新密码长度须为 8-20 位"));

        // 全空请求体
        mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("oldPassword", "newPassword")));

        // 缺少 X-Source-Client → 40003
        mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"password1\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        // 原密码仍有效
        loginOk(phone, "password1");
    }

    @Test
    void changePasswordSuccessAllowsLoginWithNewPassword() throws Exception {
        String phone = "13910000008";
        JsonNode reg = registerAndGetData(phone, "password1", "陈老师", "长沙");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        MvcResult changed = mockMvc.perform(post("/api/teachers/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"password1\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                // 契约 §2.5：响应 data = LoginResultVO（新令牌 + 教师信息），调用方须替换本地旧令牌
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").value(id))
                .andReturn();
        String changedToken = readRoot(changed).get("data").get("token").asText();

        // 库内密码为新的 BCrypt 哈希，非明文
        Teacher saved = teacherMapper.selectById(id);
        assertNotEquals("newpass123", saved.getPasswordHash());
        assertTrue(saved.getPasswordHash().startsWith("$2a$") || saved.getPasswordHash().startsWith("$2b$")
                || saved.getPasswordHash().startsWith("$2y$"));
        assertTrue(passwordEncoder.matches("newpass123", saved.getPasswordHash()));
        assertFalse(passwordEncoder.matches("password1", saved.getPasswordHash()));

        // 改密响应返回的新令牌可直接访问受保护接口
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + changedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id));

        // 旧令牌已随 token_version 自增被吊销：401 + 40101
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 旧密码登录失败，新密码登录成功
        loginFails(phone, "password1");
        String newToken = loginOk(phone, "newpass123");

        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id));
    }

    // ------------------------------------------------------------------ 辅助

    // ------------------------------------------------------------------ DELETE /me

    @Test
    void deleteMeRequiresPasswordAndInvalidatesAllTokens() throws Exception {
        JsonNode reg = registerAndGetData("13910000099", "password1", "孙老师", "杭州");
        String token = reg.get("token").asText();
        long id = reg.get("teacher").get("id").asLong();

        mockMvc.perform(post("/api/teachers/me/delete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40103));

        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/teachers/me/delete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Teacher deleted = teacherMapper.selectById(id);
        assertEquals(1, deleted.getTokenVersion());
        assertTrue(deleted.getDeletedAt() != null);

        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        loginFails("13910000099", "password1");
    }

    @Test
    void tokenForNonExistentTeacherIsRejected() throws Exception {
        String forged = "Bearer " + jwtTokenProvider.generate(88888888L, "13910000088");
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, forged))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    private JsonNode registerAndGetData(String phone, String password, String name, String city) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("password", password);
        if (name != null) {
            body.put("name", name);
        }
        if (city != null) {
            body.put("city", city);
        }
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return readRoot(result).get("data");
    }

    private String loginOk(String phone, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();
        return readRoot(result).get("data").get("token").asText();
    }

    private void loginFails(String phone, String password) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"));
    }

    private JsonNode readRoot(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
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
