package com.css.dashboard.service;

import com.css.common.enums.BillStatus;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.GlobalExceptionHandler;
import com.css.dashboard.controller.DashboardController;
import com.css.dashboard.mapper.DashboardMapper;
import com.css.dashboard.vo.DashboardTrendAggregateRow;
import com.css.dashboard.vo.DashboardTrendMonthVO;
import com.css.dashboard.vo.DashboardTrendVO;
import com.css.lesson.service.LessonQuery;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/dashboard/trend 契约与 6 个月补零单元测试（design-detail §1.1 / admin-home-charts spec）。
 * 纯 Mockito + Standalone MockMvc，不依赖数据库与服务器当前月份。
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTrendTest {

    private static final Long TEACHER_ID = 7L;
    private static final String END_MONTH = "2026-07";

    @Mock
    private DashboardMapper dashboardMapper;

    @Test
    void trendQueriesSixMonthsOnceAndPadsEmptyMonths() {
        when(dashboardMapper.selectTrendAggregate(
                TEACHER_ID,
                "2026-02",
                END_MONTH,
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 7, 31),
                LessonQuery.LIVE,
                LessonQuery.TAUGHT,
                BillStatus.PAID.getCode()))
                .thenReturn(List.of(
                        new DashboardTrendAggregateRow("2026-03", 4L, 2L, 15000L),
                        new DashboardTrendAggregateRow(END_MONTH, 1L, 0L, 5000L)));

        DashboardTrendVO result = new DashboardService(dashboardMapper).trend(TEACHER_ID, YearMonth.of(2026, 7));

        verify(dashboardMapper, times(1)).selectTrendAggregate(
                TEACHER_ID,
                "2026-02",
                END_MONTH,
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 7, 31),
                LessonQuery.LIVE,
                LessonQuery.TAUGHT,
                BillStatus.PAID.getCode());

        assertEquals(6, result.months().size());
        assertMonth(result.months().get(0), "2026-02", 0, 0, 0);
        assertMonth(result.months().get(1), "2026-03", 4, 2, 15000);
        assertMonth(result.months().get(2), "2026-04", 0, 0, 0);
        assertMonth(result.months().get(3), "2026-05", 0, 0, 0);
        assertMonth(result.months().get(4), "2026-06", 0, 0, 0);
        assertMonth(result.months().get(5), END_MONTH, 1, 0, 5000);
    }

    @Test
    void controllerTrendContractAndParameterErrors() throws Exception {
        when(dashboardMapper.selectTrendAggregate(
                TEACHER_ID, "2026-02", END_MONTH,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 7, 31),
                LessonQuery.LIVE, LessonQuery.TAUGHT, BillStatus.PAID.getCode()))
                .thenReturn(List.of(new DashboardTrendAggregateRow("2026-07", 3L, 2L, 9000L)));

        MockMvc mockMvc = standaloneMockMvc();
        JsonNode ok = jsonOf(mockMvc.perform(post("/api/dashboard/trend")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"endMonth\":\"2026-07\"}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, ok.path("code").asInt(), ok.toString());
        assertEquals(6, ok.at("/data/months").size());
        assertEquals("2026-02", ok.at("/data/months/0/month").asText());
        assertEquals(END_MONTH, ok.at("/data/months/5/month").asText());
        assertEquals(3, ok.at("/data/months/5/scheduledLessons").asInt());
        assertEquals(2, ok.at("/data/months/5/completedLessons").asInt());
        assertEquals(9000, ok.at("/data/months/5/actualIncome").asInt());

        assertEquals(40001, jsonOf(mockMvc.perform(post("/api/dashboard/trend")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn()).path("code").asInt());

        assertEquals(40002, jsonOf(mockMvc.perform(post("/api/dashboard/trend")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"endMonth\":\"2026-13\"}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn()).path("code").asInt());
    }

    private MockMvc standaloneMockMvc() {
        DashboardService service = new DashboardService(dashboardMapper);
        HandlerMethodArgumentResolver teacherResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(CurrentTeacher.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return new LoginTeacher(TEACHER_ID, "13800000000");
            }
        };
        return MockMvcBuilders.standaloneSetup(new DashboardController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(teacherResolver)
                .build();
    }

    private static JsonNode jsonOf(MvcResult result) throws Exception {
        return new ObjectMapper().readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static void assertMonth(DashboardTrendMonthVO month, String text,
                                    int scheduled, int completed, int income) {
        assertEquals(text, month.month());
        assertEquals(scheduled, month.scheduledLessons());
        assertEquals(completed, month.completedLessons());
        assertEquals(income, month.actualIncome());
    }
}
