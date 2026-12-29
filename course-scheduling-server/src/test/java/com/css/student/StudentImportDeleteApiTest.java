package com.css.student;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentImportRequest;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学生批量导入与物理删除集成测试。
 */
class StudentImportDeleteApiTest extends AbstractApiTest {

    @Autowired
    private TeacherMapper teacherMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Teacher createTeacher(String phone) {
        Teacher teacher = new Teacher();
        teacher.setPhone(phone);
        teacher.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789");
        teacher.setName("导入测试教师");
        teacher.setCity("杭州");
        teacher.setProfileCompleted(true);
        teacher.setTokenVersion(0);
        teacherMapper.insert(teacher);
        return teacher;
    }

    private String bearer(Teacher teacher) {
        return "Bearer " + jwtTokenProvider.generate(teacher.getId(), teacher.getPhone(), teacher.getTokenVersion());
    }

    private JsonNode readRoot(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void importStudentsProcessesEachRowIndependently() throws Exception {
        Teacher teacher = createTeacher("13920000001");
        StudentImportRequest req = new StudentImportRequest(List.of(
                new StudentCreateRequest("导入甲", "MALE", "PRIMARY_3", "浙江省杭州市西湖区文三路100号", "甲家长", "13800138001", "示例小学", "",
                        List.of(new PriceItemRequest(1L, 20000))),
                new StudentCreateRequest("导入乙", "FEMALE", "", "示例地址", "乙家长", "", "", "",
                        List.of(new PriceItemRequest(1L, 20000))),
                new StudentCreateRequest("导入丙", "FEMALE", "PRIMARY_4", "北京市海淀区中关村大街1号", "", "", "", "",
                        List.of(new PriceItemRequest(1L, 18000)))
        ));

        MvcResult result = mockMvc.perform(post("/api/students/import")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();

        JsonNode data = readRoot(result).get("data");
        assertEquals(3, data.get("total").asInt());
        assertEquals(2, data.get("success").asInt());
        assertEquals(1, data.get("failed").asInt());
        assertEquals(3, data.get("errors").get(0).get("row").asInt());
        assertEquals("导入乙", data.get("errors").get(0).get("name").asText());
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_student WHERE name IN ('导入甲','导入丙')", Integer.class));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_course", Integer.class));
    }

    @Test
    void deleteStudentCascadesAndEnforcesTeacherIsolation() throws Exception {
        Teacher teacher = createTeacher("13920000002");
        Teacher other = createTeacher("13920000003");
        String json = objectMapper.writeValueAsString(List.of(new PriceItemRequest(1L, 20000)));
        MvcResult created = mockMvc.perform(post("/api/students/create")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" + "\"name\":\"待删学生\",\"gradeCode\":\"PRIMARY_2\",\"prices\":" + json + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long studentId = readRoot(created).get("data").get("id").asLong();

        jdbcTemplate.update("INSERT INTO css_operation_log "
                        + "(teacher_id, student_id, object_type, object_id, action, actor_id, source_client) "
                        + "VALUES (?, ?, 'STUDENT', ?, 'STUDENT_CREATE', ?, 'web-admin')",
                teacher.getId(), studentId, studentId, teacher.getId());

        mockMvc.perform(post("/api/students/{id}/delete", studentId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));

        mockMvc.perform(post("/api/students/{id}/delete", studentId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_student WHERE id = ?", Integer.class, studentId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_course WHERE student_id = ?", Integer.class, studentId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_student_price WHERE student_id = ?", Integer.class, studentId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_operation_log WHERE student_id = ?", Integer.class, studentId));
        mockMvc.perform(post("/api/students/{id}", studentId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));
    }
}
