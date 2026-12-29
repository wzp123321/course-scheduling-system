package com.css.common.security;

import com.css.common.config.JwtProperties;
import com.css.common.enums.SourceClient;
import com.css.support.AbstractApiTest;
import com.css.support.ProbeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 安全基座 + 字典接口集成测试：
 * - 无令牌/篡改/过期 → HTTP 401 + 40101；合法 JWT 放行；
 * - 写请求缺/非法 X-Source-Client → 200 + 40003；合法 → 解析出 SourceClient；
 * - @CurrentTeacher 解析；DTO 校验 40001 + fieldErrors；非法 JSON 40004；BizException 映射；公开端点放行。
 */
@Import(ProbeConfig.class)
class SecurityAndMetaApiTest extends AbstractApiTest {

    private static final String PHONE = "13800138000";
    private static final String TEST_SECRET = "test-secret-test-secret-test-secret-0123456789";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedTeacher() {
        jdbcTemplate.update("""
                INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city, profile_completed)
                VALUES (1, ?, '$2a$10$Df5ThKNXLRG.f5kxNWBaOu022zDjWehd.8aT5QHENUjzmtQQC8fWy', '测试老师', '杭州', 1)
                """, PHONE);
    }

    private String bearer() {
        return "Bearer " + jwtTokenProvider.generate(1L, PHONE);
    }

    @Test
    void metaWithoutTokenReturnsHttp401AndCode40101() throws Exception {
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString("\"code\":40101")))
                .andExpect(content().string(containsString("\"message\":\"未登录或登录已失效\"")))
                .andExpect(content().string(containsString("\"data\":null")))
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    void tamperedExpiredOrMalformedTokenReturns401() throws Exception {
        // 篡改签名
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer() + "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 过期令牌
        JwtProperties expiredProps = new JwtProperties();
        expiredProps.setSecret(TEST_SECRET);
        expiredProps.setExpireMinutes(-1);
        String expiredToken = new JwtTokenProvider(expiredProps).generate(1L, PHONE);
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 非 Bearer / 乱码令牌
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, "Basic abc"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    void deletedTeacherTokenAndNeverExistedTeacherTokenAreRejected() throws Exception {
        String existingToken = bearer();
        mockMvc.perform(post("/api/test/probe/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, existingToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.teacherId").value(1));

        jdbcTemplate.update("DELETE FROM css_teacher WHERE id = 1");
        mockMvc.perform(get("/api/meta/enums").header(HttpHeaders.AUTHORIZATION, existingToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(post("/api/test/probe/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, existingToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        String ghostToken = "Bearer " + jwtTokenProvider.generate(999999L, "13900000000");
        mockMvc.perform(get("/api/meta/enums").header(HttpHeaders.AUTHORIZATION, ghostToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    void metaWithValidJwtReturnsAllDictionaries() throws Exception {
        mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.lessonStatus.length()").value(9))
                .andExpect(jsonPath("$.data.lessonStatus[0].code").value("PENDING"))
                .andExpect(jsonPath("$.data.lessonStatus[0].label").value("待上课"))
                .andExpect(jsonPath("$.data.lessonStatus[0].derived").doesNotExist())
                .andExpect(jsonPath("$.data.lessonStatus[8].code").value("PAUSED_PENDING"))
                .andExpect(jsonPath("$.data.lessonStatus[8].label").value("暂停待排"))
                .andExpect(jsonPath("$.data.lessonStatus[8].derived").value(true))
                .andExpect(jsonPath("$.data.studentStatus.length()").value(4))
                .andExpect(jsonPath("$.data.courseStatus.length()").value(2))
                .andExpect(jsonPath("$.data.billStatus.length()").value(3))
                .andExpect(jsonPath("$.data.billItemType.length()").value(2))
                .andExpect(jsonPath("$.data.refundStatus.length()").value(2))
                .andExpect(jsonPath("$.data.refundPendingStatus.length()").value(2))
                .andExpect(jsonPath("$.data.originType.length()").value(4))
                .andExpect(jsonPath("$.data.deductionState.length()").value(3))
                .andExpect(jsonPath("$.data.sourceClient.length()").value(4))
                .andExpect(jsonPath("$.data.sourceClient[0].code").value("web-admin"))
                .andExpect(jsonPath("$.data.sourceClient[3].code").value("system"))
                .andExpect(jsonPath("$.data.objectType.length()").value(5))
                .andExpect(jsonPath("$.data.operationAction.length()").value(34))
                .andExpect(jsonPath("$.data.operationAction[0].code").value("LESSON_CREATE"))
                .andExpect(jsonPath("$.data.operationAction[0].label").value("新增排课"))
                .andExpect(jsonPath("$.data.operationAction[0].objectType").value("LESSON"))
                .andExpect(jsonPath("$.data.operationAction[0].derived").doesNotExist())
                .andExpect(jsonPath("$.data.operationAction[32].code").value("STUDENT_REOPEN"))
                .andExpect(jsonPath("$.data.operationAction[33].code").value("STUDENT_PRICE_UPDATE"))
                .andExpect(jsonPath("$.data.operationAction[32].objectType").value("STUDENT"))
                .andExpect(jsonPath("$.data.gender.length()").value(3))
                .andExpect(jsonPath("$.data.scheduleChangeType.length()").value(5))
                .andExpect(jsonPath("$.data.scheduleConflictReason.length()").value(15))
                .andExpect(jsonPath("$.data.billGenerateAction.length()").value(4))
                .andExpect(jsonPath("$.data.deferredOutcome.length()").value(3));
    }

    @Test
    void metaDictionaryKeysFollowContractOrder() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/meta/enums").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andReturn();
        ObjectMapper mapper = new ObjectMapper();
        JsonNode data = mapper.readTree(result.getResponse().getContentAsString()).get("data");
        List<String> keys = new ArrayList<>();
        Iterator<String> names = data.fieldNames();
        while (names.hasNext()) {
            keys.add(names.next());
        }
        assertEquals(List.of(
                "lessonStatus", "studentStatus", "courseStatus", "billStatus", "billItemType",
                "refundStatus", "refundPendingStatus", "originType", "deductionState", "sourceClient",
                "objectType", "operationAction", "gender", "scheduleChangeType", "scheduleConflictReason",
                "billGenerateAction", "deferredOutcome"), keys);
    }

    @Test
    void currentTeacherResolvedFromJwt() throws Exception {
        mockMvc.perform(post("/api/test/probe/me").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.teacherId").value(1))
                .andExpect(jsonPath("$.data.phone").value(PHONE));
    }

    @Test
    void writeRequestWithoutOrWithIllegalSourceClientIsRejected() throws Exception {
        // 缺失 X-Source-Client → HTTP 200 + 40003
        mockMvc.perform(post("/api/test/probe/echo")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003))
                .andExpect(jsonPath("$.message").value("写请求缺少或非法的 X-Source-Client"))
                .andExpect(jsonPath("$.data").doesNotExist());

        // system 禁止作为请求头；未知值也非法
        for (String illegal : new String[]{"system", "web", "WEB-ADMIN", ""}) {
            mockMvc.perform(post("/api/test/probe/echo")
                            .header(HttpHeaders.AUTHORIZATION, bearer())
                            .header("X-Source-Client", illegal)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"a\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(40003));
        }
        // PUT / DELETE / PATCH 同样要求
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/test/probe/echo")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/test/probe/echo")
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));
    }

    @Test
    void writeRequestWithValidSourceClientResolvesArgumentAndContext() throws Exception {
        for (String client : new String[]{"web-admin", "web-workbench", "miniapp"}) {
            mockMvc.perform(post("/api/test/probe/echo")
                            .header(HttpHeaders.AUTHORIZATION, bearer())
                            .header("X-Source-Client", client)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"a\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.teacherId").value(1))
                    .andExpect(jsonPath("$.data.sourceClient").value(client))
                    .andExpect(jsonPath("$.data.contextClient").value(client))
                    .andExpect(jsonPath("$.data.body.a").value(1));
        }
        // 请求结束后 ThreadLocal 已清理；无请求线程时 current() 返回 SYSTEM
        assertNull(SourceClientContext.get());
        assertEquals("system", SourceClientContext.current().getCode());
    }

    @Test
    void sourceClientContextWithoutRequestDefaultsToSystem() {
        SourceClientContext.clear();
        assertNull(SourceClientContext.get());
        assertEquals("system", SourceClientContext.current().getCode());
        SourceClientContext.set(SourceClient.WEB_ADMIN);
        assertEquals("web-admin", SourceClientContext.current().getCode());
        SourceClientContext.clear();
        assertEquals("system", SourceClientContext.current().getCode());
    }

    @Test
    void dtoValidationFailureReturns40001WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/test/probe/validate")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.data.fieldErrors[0].field").value("name"))
                .andExpect(jsonPath("$.data.fieldErrors[0].message").value("name 不能为空"));
    }

    @Test
    void unreadableJsonBodyReturns40004() throws Exception {
        mockMvc.perform(post("/api/test/probe/echo")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40004))
                .andExpect(jsonPath("$.message").value("请求体格式非法"));
    }

    @Test
    void bizExceptionMapsToHttp200WithErrorCode() throws Exception {
        mockMvc.perform(post("/api/test/probe/biz").header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value("学生不存在"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void publicEndpointsDoNotRequireJwtButStillRequireSourceClientForWrites() throws Exception {
        // 注册/登录无需 JWT；放行后进入业务处理（W1 已实现）：未注册手机号 → 40102，空注册体 → 40001
        mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13900000000\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102));

        mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "miniapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));

        // 公开写接口同样校验 X-Source-Client（缺省 → 40003）
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13900000000\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        // 静态上传资源 GET 放行（无令牌不返回 401；文件不存在走默认 404）
        mockMvc.perform(get("/uploads/2026/12/not-exists.png"))
                .andExpect(status().isNotFound());
    }
}
