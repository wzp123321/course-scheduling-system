package com.css.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.auth.service.LoginAttemptGuard;
import com.css.auth.service.WechatOpenidResolver;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 小程序微信绑定 / 解绑集成测试（tasks.md 1.3；api-contract.md §2.2b–§2.2c）：
 * 绑定成功签发 JWT 且与 /api/auth/login 口径一致、手机号未注册 40106（单独提示）、
 * 密码错误与退避期 40102、openid 已被其他教师占用 40904、解绑（幂等）后可重绑。
 * WechatOpenidResolver 用 MockitoBean 替换，不依赖真实微信服务。
 */
class WechatAuthServiceTest extends AbstractApiTest {

    private static final String CODE_OK = "code-ok";
    // 同类各用例共享测试库（上下文每类只重建一次），各用例使用独立 openid 避免跨用例占用
    private static final String OPENID_BIND = "openid-bind-success";
    private static final String OPENID_OCCUPIED = "openid-occupied";
    private static final String OPENID_REBIND = "openid-rebind";

    @MockitoBean
    private WechatOpenidResolver wechatOpenidResolver;

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private LoginAttemptGuard loginAttemptGuard;

    @BeforeEach
    @AfterEach
    void resetLoginGuard() {
        loginAttemptGuard.reset();
    }

    @BeforeEach
    void stubDefaultResolver() {
        // 默认任何 code 均按微信授权失败处理（40104），各用例按需覆盖指定 code
        lenient().when(wechatOpenidResolver.resolveOpenid(anyString()))
                .thenThrow(BizException.of(ErrorCode.WECHAT_AUTH_FAILED));
    }

    // ------------------------------------------------------------------ 绑定成功

    @Test
    void bindSuccessIssuesJwtConsistentWithLogin() throws Exception {
        String phone = "13900002101";
        long id = registerOk(phone, "password1", "周老师", "杭州");
        doReturn(OPENID_BIND).when(wechatOpenidResolver).resolveOpenid(CODE_OK);

        MvcResult bindResult = mockMvc.perform(bindRequest(phone, "password1", CODE_OK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.teacher.id").value(id))
                .andExpect(jsonPath("$.data.teacher.phone").value(phone))
                .andExpect(jsonPath("$.data.teacher.openid").value(OPENID_BIND))
                .andReturn();
        String bindToken = readData(bindResult).get("token").asText();

        // 签发的 JWT 与 /api/auth/login 口径一致：同 sub(teacherId)、phone、tokenVersion
        LoginTeacher bound = jwtTokenProvider.parse(bindToken);
        assertEquals(id, bound.id());
        assertEquals(phone, bound.phone());

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        LoginTeacher login = jwtTokenProvider.parse(readData(loginResult).get("token").asText());
        assertEquals(login.id(), bound.id());
        assertEquals(login.phone(), bound.phone());
        assertEquals(login.tokenVersion(), bound.tokenVersion());

        // openid 已落库，且绑定令牌可访问受保护接口
        assertEquals(OPENID_BIND, teacherMapper.selectById(id).getOpenid());
        mockMvc.perform(post("/api/teachers/me")
                        .header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bindToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.openid").value(OPENID_BIND));
    }

    // ------------------------------------------------------------------ 手机号未注册

    @Test
    void unregisteredPhoneReturns40106WithRegisterHint() throws Exception {
        doReturn(OPENID_BIND).when(wechatOpenidResolver).resolveOpenid(CODE_OK);

        mockMvc.perform(bindRequest("13900002999", "password1", CODE_OK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40106))
                .andExpect(jsonPath("$.message").value("该手机号尚未注册，请先在电脑端注册教师账号"))
                .andExpect(jsonPath("$.data").doesNotExist());

        // 40106 失败计入退避：同手机号连续 5 次后进入退避期，返回统一 40102
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(bindRequest("13900002999", "password1", CODE_OK))
                    .andExpect(jsonPath("$.code").value(40106));
        }
        mockMvc.perform(bindRequest("13900002999", "password1", CODE_OK))
                .andExpect(jsonPath("$.code").value(40102));
    }

    // ------------------------------------------------------------------ 密码错误与退避

    @Test
    void wrongPasswordAndBackoffReturn40102() throws Exception {
        String phone = "13900002102";
        registerOk(phone, "password1", "退避老师", "成都");
        doReturn(OPENID_BIND).when(wechatOpenidResolver).resolveOpenid(CODE_OK);

        // 密码错误：40102，文案与 Web 登录一致
        mockMvc.perform(bindRequest(phone, "wrongpass1", CODE_OK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist());

        // 60 秒窗口内累计 5 次失败后进入退避期：即使密码正确也返回 40102
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(bindRequest(phone, "wrongpass1", CODE_OK))
                    .andExpect(jsonPath("$.code").value(40102));
        }
        mockMvc.perform(bindRequest(phone, "password1", CODE_OK))
                .andExpect(jsonPath("$.code").value(40102))
                .andExpect(jsonPath("$.message").value("手机号或密码错误"));
    }

    // ------------------------------------------------------------------ openid 占用

    @Test
    void openidOccupiedByOtherTeacherReturns40904() throws Exception {
        long teacherA = registerOk("13900002103", "password1", "甲老师", "杭州");
        long teacherB = registerOk("13900002104", "password1", "乙老师", "上海");
        doReturn(OPENID_OCCUPIED).when(wechatOpenidResolver).resolveOpenid(CODE_OK);

        // 甲先绑定成功
        mockMvc.perform(bindRequest("13900002103", "password1", CODE_OK))
                .andExpect(jsonPath("$.code").value(0));

        // 乙用同一微信绑定：40904，双方 openid 均不被改写
        mockMvc.perform(bindRequest("13900002104", "password1", CODE_OK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40904))
                .andExpect(jsonPath("$.message").value("该微信已绑定其他账号"))
                .andExpect(jsonPath("$.data").doesNotExist());

        assertEquals(OPENID_OCCUPIED, teacherMapper.selectById(teacherA).getOpenid());
        assertNull(teacherMapper.selectById(teacherB).getOpenid());
    }

    // ------------------------------------------------------------------ 解绑与重绑

    @Test
    void unbindThenRebindSameOpenidSucceeds() throws Exception {
        String phone = "13900002105";
        registerOk(phone, "password1", "丙老师", "广州");
        doReturn(OPENID_REBIND).when(wechatOpenidResolver).resolveOpenid(CODE_OK);

        MvcResult bindResult = mockMvc.perform(bindRequest(phone, "password1", CODE_OK))
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        String token = readData(bindResult).get("token").asText();

        // 解绑：清空 openid；解绑幂等（未绑定时也成功）
        mockMvc.perform(unbindRequest(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(unbindRequest(token))
                .andExpect(jsonPath("$.code").value(0));
        assertNull(teacherMapper.selectOne(new LambdaQueryWrapper<Teacher>()
                .eq(Teacher::getPhone, phone)).getOpenid());

        // 解绑后可用同一微信重绑成功
        mockMvc.perform(bindRequest(phone, "password1", CODE_OK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.teacher.openid").value(OPENID_REBIND));
    }

    // ------------------------------------------------------------------ 辅助

    private long registerOk(String phone, String password, String name, String city) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\""
                + (name == null ? "" : ",\"name\":\"" + name + "\"")
                + (city == null ? "" : ",\"city\":\"" + city + "\"") + "}";
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return readData(result).get("teacher").get("id").asLong();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder bindRequest(
            String phone, String password, String code) {
        return post("/api/auth/wechat/bind")
                .header("X-Source-Client", "miniapp")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder unbindRequest(String token) {
        return post("/api/auth/wechat/unbind")
                .header("X-Source-Client", "miniapp")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private com.fasterxml.jackson.databind.JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }
}
