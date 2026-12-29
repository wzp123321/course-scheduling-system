package com.css.common.region;

import com.css.common.security.JwtTokenProvider;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/meta/regions 省市区联动接口契约。 */
class RegionApiTest extends AbstractApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void seedTeacher() {
        jdbcTemplate.update("""
                INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city, profile_completed)
                VALUES (1, '13800138000', '$2a$10$Df5ThKNXLRG.f5kxNWBaOu022zDjWehd.8aT5QHENUjzmtQQC8fWy', '测试老师', '杭州', 1)
                """);
    }

    private String bearer() {
        return "Bearer " + jwtTokenProvider.generate(1L, "13800138000");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder regions(String body) {
        return post("/api/meta/regions")
                .header("X-Source-Client", "web-admin")
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    void provincesCitiesAndDistrictsLinkByParentCode() throws Exception {
        mockMvc.perform(regions("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(34))
                .andExpect(jsonPath("$.data[0].code").value("110000"))
                .andExpect(jsonPath("$.data[0].name").value("北京市"))
                .andExpect(jsonPath("$.data[0].level").value(1));

        mockMvc.perform(regions("{\"level\":2,\"parentCode\":\"330000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].code").value("330100"))
                .andExpect(jsonPath("$.data[0].name").value("杭州市"))
                .andExpect(jsonPath("$.data[0].parentCode").value("330000"))
                .andExpect(jsonPath("$.data[0].level").value(2));

        mockMvc.perform(regions("{\"level\":3,\"parentCode\":\"330100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(13))
                .andExpect(jsonPath("$.data[0].code").value("330102"))
                .andExpect(jsonPath("$.data[0].name").value("上城区"));

        // 港澳台作为中国行政区划一并预制
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_region WHERE level = 1 AND code = '810000' AND name = '香港特别行政区'",
                Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_region WHERE level = 1 AND code = '710000' AND name = '台湾省'",
                Integer.class));
    }

    @Test
    void invalidRegionQueryReturns40001() throws Exception {
        mockMvc.perform(regions("{\"level\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(regions("{\"level\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(regions("{\"level\":3,\"parentCode\":\"33\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
    }
}
