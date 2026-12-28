package com.css.integration;

import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.RefundItemMapper;
import com.css.billing.mapper.RefundMapper;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.common.log.OperationLogMapper;
import com.css.schedule.ScheduleTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 8.1/8.2 集成测试公共基座。
 *
 * <p>复用 {@link ScheduleTestSupport} 的教师/时段/科目造数、排课保存与 MockMvc 辅助；
 * 补充「经 HTTP 建档 + 解析成功响应 + 跨教师调用断言」能力。测试主体（学生、排课保存、账单、
 * 课次、退课、退费）尽量走真实 API；Mapper 仅用于准备教师/时段与读取落库结果。</p>
 */
public abstract class IntegrationTestSupport extends ScheduleTestSupport {

    @Autowired protected BillItemMapper billItemMapper;
    @Autowired protected BillDeductionMapper billDeductionMapper;
    @Autowired protected RefundMapper refundMapper;
    @Autowired protected RefundItemMapper refundItemMapper;
    @Autowired protected RefundPendingMapper refundPendingMapper;
    @Autowired protected OperationLogMapper operationLogMapper;

    /** 解析响应并要求 code = 0，返回 data。 */
    protected JsonNode dataOk(MvcResult result) throws Exception {
        JsonNode root = jsonOf(result);
        assertEquals(0, root.path("code").asInt(), "响应应成功: " + root);
        return root.path("data");
    }

    /** 经 POST /api/students 建档（单学科），返回 StudentDetailVO。 */
    protected JsonNode createStudentViaApi(long teacherId, String name, long subjectId, int unitPrice)
            throws Exception {
        return createStudentViaApi(teacherId, name, Map.of(subjectId, unitPrice));
    }

    /** 经 POST /api/students 建档（多学科），返回 StudentDetailVO。 */
    protected JsonNode createStudentViaApi(long teacherId, String name, Map<Long, Integer> prices)
            throws Exception {
        List<Map<String, Object>> priceItems = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : prices.entrySet()) {
            priceItems.add(map("subjectId", entry.getKey(), "unitPrice", entry.getValue()));
        }
        Map<String, Object> body = map("name", name, "gradeCode", "SENIOR_1", "prices", priceItems);
        MvcResult result = postReq(teacherId, SOURCE_ADMIN, "/api/students",
                objectMapper.writeValueAsString(body));
        return dataOk(result);
    }

    /** 以 web-admin 来源提交通用写操作并要求 code = 0，返回 data。 */
    protected JsonNode postOk(long teacherId, String path, Object body) throws Exception {
        String json = body == null ? null : objectMapper.writeValueAsString(body);
        return dataOk(postReq(teacherId, SOURCE_ADMIN, path, json));
    }

    /**
     * 以指定 HTTP 方法发起请求并断言响应 code（用于跨教师越权等负向断言）。
     * 写请求自动附带 web-admin 来源头，保证失败原因只可能是归属/业务校验，而非缺来源头。
     */
    protected JsonNode callWithCode(long teacherId, String method, String path, Object body, int expectedCode)
            throws Exception {
        MockHttpServletRequestBuilder builder = switch (method) {
            case "GET" -> get(path);
            case "POST" -> post(path);
            case "PUT" -> put(path);
            case "DELETE" -> delete(path);
            default -> throw new IllegalArgumentException("不支持的 HTTP 方法: " + method);
        };
        builder.header(HttpHeaders.AUTHORIZATION, bearer(teacherId));
        if (!"GET".equals(method)) {
            builder.header("X-Source-Client", SOURCE_ADMIN);
            if (body != null) {
                builder.contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
            }
        }
        MvcResult result = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
        JsonNode root = jsonOf(result);
        assertEquals(expectedCode, root.path("code").asInt(),
                method + " " + path + " 响应 code 不符: " + root);
        return root;
    }

    /** 跨教师访问（不存在或非本人）统一 40401。 */
    protected void assertNotFound(long teacherId, String method, String path, Object body) throws Exception {
        callWithCode(teacherId, method, path, body, 40401);
    }
}
