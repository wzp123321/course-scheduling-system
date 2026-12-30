package com.css.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.auth.service.LoginAttemptGuard;
import com.css.common.config.JwtProperties;
import com.css.common.security.JwtTokenProvider;
import com.css.common.security.LoginTeacher;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 注册 / 登录接口集成测试（tasks.md 2.1；api-contract.md §2.1–§2.2）：
 * 注册成功（token+teacher、BCrypt 哈希落库）、无画像注册 profileCompleted=false、重复手机号 40901、
 * 参数非法 40001 + fieldErrors、缺 X-Source-Client 40003、登录成功刷新 lastLoginAt、
 * 错误密码/不存在手机号统一 40102、无令牌访问 401 + 40101。
 */
class AuthApiTest extends AbstractApiTest {

    private static final String DATETIME_REGEX = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";
    private static final DateTimeFormatter DATETIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Autowired
    private LoginAttemptGuard loginAttemptGuard;

    @BeforeEach
    @AfterEach
    void resetLoginGuard() {
        loginAttemptGuard.reset();
    }

    // ------------------------------------------------------------------ 注册

    @Test
    void registerSuccessReturnsTokenAndTeacherAndStoresBcryptHash() throws Exception {
        String phone = "13900000001";

        MvcResult result = mockMvc.perform(registerRequest(phone, "password1", "王老师", "杭州", "miniapp"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").isNumber())
                .andExpect(jsonPath("$.data.teacher.phone").value(phone))
                .andExpect(jsonPath("$.data.teacher.name").value("王老师"))
                .andExpect(jsonPath("$.data.teacher.city").value("杭州"))
                .andExpect(jsonPath("$.data.teacher.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.teacher.lastLoginAt").value(org.hamcrest.Matchers.matchesRegex(DATETIME_REGEX)))
                .andExpect(jsonPath("$.data.teacher.createdAt").value(org.hamcrest.Matchers.matchesRegex(DATETIME_REGEX)))
                .andReturn();

        JsonNode data = readData(result);
        long id = data.get("teacher").get("id").asLong();
        assertTrue(id > 0);
        assertNotNull(data.get("teacher").get("lastLoginAt"), "注册时同步记录 lastLoginAt");
        assertFalse(data.get("teacher").get("lastLoginAt").isNull());

        // token 可解析且载荷 sub=teacherId、phone
        String token = data.get("token").asText();
        LoginTeacher parsed = jwtTokenProvider.parse(token);
        assertEquals(id, parsed.id());
        assertEquals(phone, parsed.phone());

        // 密码以 BCrypt 加盐哈希落库，非明文
        Teacher saved = teacherMapper.selectById(id);
        assertNotNull(saved);
        String hash = saved.getPasswordHash();
        assertNotEquals("password1", hash);
        assertFalse(hash.contains("password1"));
        assertTrue(hash.startsWith("$2a$") || hash.startsWith("$2b$") || hash.startsWith("$2y$"),
                "应为 BCrypt 哈希: " + hash);
        assertTrue(passwordEncoder.matches("password1", hash));
        assertEquals("王老师", saved.getName());
        assertEquals("杭州", saved.getCity());
        assertTrue(saved.getProfileCompleted());
        assertNotNull(saved.getLastLoginAt());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    void registerWithoutProfileMarksProfileIncomplete() throws Exception {
        // 仅手机号 + 密码
        JsonNode onlyAccount = registerOk("13900000002", "password1", null, null);
        assertFalse(onlyAccount.get("teacher").get("profileCompleted").asBoolean());
        assertEquals("", onlyAccount.get("teacher").get("name").asText());
        assertEquals("", onlyAccount.get("teacher").get("city").asText());

        // 只填姓名仍为未完善
        JsonNode onlyName = registerOk("13900000003", "password1", "李老师", null);
        assertFalse(onlyName.get("teacher").get("profileCompleted").asBoolean());
        assertEquals("李老师", onlyName.get("teacher").get("name").asText());

        // 空白姓名按未填处理（trim 后空串），不计入已完善
        JsonNode blankName = registerOk("13900000004", "password1", "   ", "上海");
        assertFalse(blankName.get("teacher").get("profileCompleted").asBoolean());
        assertEquals("", blankName.get("teacher").get("name").asText());
        assertEquals("上海", blankName.get("teacher").get("city").asText());

        // 只填城市
        JsonNode onlyCity = registerOk("13900000011", "password1", null, "广州");
        assertFalse(onlyCity.get("teacher").get("profileCompleted").asBoolean());
        assertEquals("广州", onlyCity.get("teacher").get("city").asText());
    }

    @Test
    void registerDuplicatePhoneReturns40901() throws Exception {
        String phone = "13900000005";
        registerOk(phone, "password1", "赵老师", "北京");

        MvcResult second = mockMvc.perform(registerRequest(phone, "password2", "新人", "上海", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40901))
                .andExpect(jsonPath("$.message").value("手机号已注册"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andReturn();
        assertEquals(40901, readRoot(second).get("code").asInt());

        // 原记录未被覆盖，仍只有一条
        Long count = teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, phone));
        assertEquals(1L, count);
        Teacher saved = teacherMapper.selectOne(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, phone));
        assertEquals("赵老师", saved.getName());
        assertTrue(passwordEncoder.matches("password1", saved.getPasswordHash()));
    }

    @Test
    void registerInvalidParamsReturns40001WithFieldErrors() throws Exception {
        String tooLong = "师".repeat(21);

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"12345\",\"password\":\"short\",\"name\":\"" + tooLong
                                + "\",\"city\":\"" + tooLong + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("phone", "password", "name", "city")))
                .andReturn();

        Map<String, List<String>> errors = fieldErrors(readRoot(result));
        assertTrue(errors.get("phone").contains("手机号格式不正确，须为 11 位且以 1 开头"));
        assertTrue(errors.get("password").contains("密码长度须为 8-20 位"));
        assertTrue(errors.get("name").contains("姓名不能超过 20 个字符"));
        assertTrue(errors.get("city").contains("城市不能超过 20 个字符"));

        // 缺少必填字段
        MvcResult missing = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("phone", "password")))
                .andReturn();
        Map<String, List<String>> missingErrors = fieldErrors(readRoot(missing));
        assertTrue(missingErrors.get("phone").contains("手机号不能为空"));
        assertTrue(missingErrors.get("password").contains("密码不能为空"));

        // 密码超长（>20）
        mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13900000012\",\"password\":\"" + "p".repeat(21) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("password")));

        // 非法参数不落库
        assertEquals(0L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, "12345")));
        assertEquals(0L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, "13900000012")));
    }

    @Test
    void registerWithoutOrWithIllegalSourceClientReturns40003AndDoesNotPersist() throws Exception {
        String phone = "13900000006";
        mockMvc.perform(registerRequest(phone, "password1", null, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003))
                .andExpect(jsonPath("$.message").value("写请求缺少或非法的 X-Source-Client"))
                .andExpect(jsonPath("$.data").doesNotExist());

        for (String illegal : new String[]{"system", "web", "WEB-ADMIN"}) {
            mockMvc.perform(registerRequest(phone, "password1", null, null, illegal))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(40003));
        }

        assertEquals(0L, teacherMapper.selectCount(new LambdaQueryWrapper<Teacher>().eq(Teacher::getPhone, phone)));
    }

    // ------------------------------------------------------------------ 登录

    @Test
    void loginSuccessReturnsTokenAndUpdatesLastLoginAt() throws Exception {
        String phone = "13900000007";
        JsonNode reg = registerOk(phone, "password1", "孙老师", "成都");
        long id = reg.get("teacher").get("id").asLong();

        // 回拨 last_login_at，验证登录会刷新
        LocalDateTime old = LocalDateTime.of(2020, 1, 1, 8, 0, 0);
        teacherMapper.update(null, new LambdaUpdateWrapper<Teacher>()
                .eq(Teacher::getId, id)
                .set(Teacher::getLastLoginAt, old));

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-workbench")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").value(id))
                .andExpect(jsonPath("$.data.teacher.phone").value(phone))
                .andExpect(jsonPath("$.data.teacher.name").value("孙老师"))
                .andExpect(jsonPath("$.data.teacher.city").value("成都"))
                .andExpect(jsonPath("$.data.teacher.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.teacher.lastLoginAt").value(org.hamcrest.Matchers.matchesRegex(DATETIME_REGEX)))
                .andReturn();

        JsonNode data = readData(result);
        String token = data.get("token").asText();
        LoginTeacher parsed = jwtTokenProvider.parse(token);
        assertEquals(id, parsed.id());
        assertEquals(phone, parsed.phone());

        Teacher saved = teacherMapper.selectById(id);
        assertTrue(saved.getLastLoginAt().isAfter(old), "登录应刷新 last_login_at");
        LocalDateTime voLastLoginAt = LocalDateTime.parse(data.get("teacher").get("lastLoginAt").asText(), DATETIME_FORMATTER);
        assertEquals(saved.getLastLoginAt(), voLastLoginAt);

        // 登录返回的令牌可访问受保护接口
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void loginWrongPasswordAndUnknownPhoneBothReturn40102() throws Exception {
        String phone = "13900000008";
        registerOk(phone, "password1", null, null);

        MvcResult wrongPassword = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"wrongpass1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andReturn();

        MvcResult unknownPhone = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13900009999\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andReturn();

        // 两种失败响应完全一致，不泄露账号是否存在
        assertEquals(wrongPassword.getResponse().getContentAsString(),
                unknownPhone.getResponse().getContentAsString());
    }

    @Test
    void loginBackoffAfterRepeatedFailuresReturns40102EvenForCorrectPassword() throws Exception {
        String phone = "13900000042";
        registerOk(phone, "password1", "退避老师", "杭州");

        // 60 秒窗口内连续 5 次密码错误
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .header("X-Source-Client", "web-admin")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"phone\":\"" + phone + "\",\"password\":\"wrongpass1\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(40102))
                    .andExpect(jsonPath("$.message").value("手机号或密码错误"))
                    .andExpect(jsonPath("$.data").doesNotExist());
        }

        // 退避期内即使密码正确也返回同一错误码与文案
        mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void loginInvalidParamsReturns40001WithFieldErrors() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors[*].field", hasItems("phone", "password")))
                .andReturn();

        Map<String, List<String>> errors = fieldErrors(readRoot(result));
        assertTrue(errors.get("phone").contains("手机号不能为空"));
        assertTrue(errors.get("password").contains("密码不能为空"));

        // 登录同样要求 X-Source-Client
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13900000009\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
    }

    // ------------------------------------------------------------------ 改密吊销

    @Test
    void changePasswordRevokesOldTokenAndReturnsUsableNewToken() throws Exception {
        String phone = "13900000041";
        JsonNode reg = registerOk(phone, "password1", "改密老师", "杭州");
        long id = reg.get("teacher").get("id").asLong();
        String oldToken = reg.get("token").asText();

        MvcResult changed = mockMvc.perform(post("/api/teachers/me/password")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"password1\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").value(id))
                .andExpect(jsonPath("$.data.teacher.phone").value(phone))
                .andReturn();
        String newToken = readData(changed).get("token").asText();
        assertNotEquals(oldToken, newToken);

        // 旧令牌立即失效：401 + 40101
        mockMvc.perform(post("/api/teachers/me")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 新令牌可继续访问受保护接口
        mockMvc.perform(post("/api/teachers/me")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id));
    }

    // ------------------------------------------------------------------ 令牌刷新

    @Test
    void expiredTokenRefreshesToNewValidToken() throws Exception {
        String phone = "13900000031";
        JsonNode reg = registerOk(phone, "password1", "刷新老师", "杭州");
        long id = reg.get("teacher").get("id").asLong();
        String expired = expiredProvider().generate(id, phone, 0);

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + expired + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").value(id))
                .andReturn();
        String fresh = readData(result).get("token").asText();
        assertNotEquals(expired, fresh);

        mockMvc.perform(post("/api/teachers/me")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void deletedTeacherExpiredTokenCannotRefresh() throws Exception {
        String phone = "13900000032";
        JsonNode reg = registerOk(phone, "password1", "注销老师", "杭州");
        String expired = expiredProvider().generate(reg.get("teacher").get("id").asLong(), phone, 0);

        mockMvc.perform(post("/api/teachers/me/delete")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + reg.get("token").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + expired + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    void sessionBeyondMaxLifetimeCannotRefresh() throws Exception {
        String phone = "13900000034";
        JsonNode reg = registerOk(phone, "password1", "超期老师", "杭州");
        long id = reg.get("teacher").get("id").asLong();
        String expiredOldSession = expiredProvider().generate(id, phone, 0,
                Instant.now().getEpochSecond() - 31L * 86400L);

        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + expiredOldSession + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    private JwtTokenProvider expiredProvider() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(jwtSecret);
        properties.setExpireMinutes(-1);
        return new JwtTokenProvider(properties);
    }

    // ------------------------------------------------------------------ 未认证

    @Test
    void protectedTeacherEndpointsWithoutTokenReturnHttp401And40101() throws Exception {
        // GET /api/teachers/me 无令牌
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(40101))
                .andExpect(jsonPath("$.message").value("未登录或登录已失效"))
                .andExpect(jsonPath("$.data").doesNotExist());

        // 非法令牌
        mockMvc.perform(post("/api/teachers/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 写接口：带合法来源端但无令牌 → 401 + 40101
        mockMvc.perform(post("/api/teachers/me/profile")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"王老师\",\"city\":\"杭州\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        mockMvc.perform(post("/api/teachers/me/password")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"password1\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ------------------------------------------------------------------ 辅助

    private MockHttpServletRequestBuilder registerRequest(String phone, String password, String name, String city,
                                                          String sourceClient) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("password", password);
        if (name != null) {
            body.put("name", name);
        }
        if (city != null) {
            body.put("city", city);
        }
        MockHttpServletRequestBuilder builder = post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (sourceClient != null) {
            builder.header("X-Source-Client", sourceClient);
        }
        return builder;
    }

    private JsonNode registerOk(String phone, String password, String name, String city) throws Exception {
        MvcResult result = mockMvc.perform(registerRequest(phone, password, name, city, "miniapp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return readData(result);
    }

    private JsonNode readRoot(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return readRoot(result).get("data");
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
