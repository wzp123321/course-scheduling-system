package com.css.subject;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.service.SubjectService;
import com.css.support.AbstractApiTest;
import com.css.support.TestAuthFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学科只读接口集成测试（tasks 3.1）：种子语文、enabledOnly、sort_order/id 排序、
 * 当前教师隔离的 studentCount 与 priceMin/priceMax、无写接口、预留 getExistingOrThrow/getEnabledOrThrow。
 */
@Transactional
class SubjectApiTest extends AbstractApiTest {

    @Autowired
    private SubjectMapper subjectMapper;

    @Autowired
    private StudentMapper studentMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private StudentPriceMapper studentPriceMapper;

    @Autowired
    private SubjectService subjectService;

    @Autowired
    private TeacherMapper teacherMapper;

    private String bearer(long teacherId) {
        TestAuthFixtures.ensureTeacher(teacherMapper, teacherId);
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1380000" + teacherId);
    }

    private JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode getSubjects(long teacherId, String query) throws Exception {
        String url = "/api/subjects" + (query == null ? "" : "?" + query);
        MvcResult result = mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return jsonOf(result).get("data");
    }

    private List<String> names(JsonNode array) {
        List<String> names = new ArrayList<>();
        for (JsonNode node : array) {
            names.add(node.get("name").asText());
        }
        return names;
    }

    private JsonNode findByName(JsonNode array, String name) {
        for (JsonNode node : array) {
            if (name.equals(node.get("name").asText())) {
                return node;
            }
        }
        throw new AssertionError("学科未返回: " + name);
    }

    private Subject seedChinese() {
        Subject subject = subjectMapper.selectOne(
                new LambdaQueryWrapper<Subject>().eq(Subject::getName, "语文"));
        assertNotNull(subject, "V2 种子应存在语文");
        return subject;
    }

    private Subject insertSubject(String name, boolean enabled, int sortOrder) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(enabled);
        subject.setSortOrder(sortOrder);
        subjectMapper.insert(subject);
        assertNotNull(subject.getId());
        return subject;
    }

    private Student insertStudent(String name, String status) {
        Student student = new Student();
        student.setName(name);
        student.setGradeCode("SENIOR_1");
        student.setStatus(status);
        studentMapper.insert(student);
        assertNotNull(student.getId());
        return student;
    }

    private Course insertCourse(long teacherId, long studentId, long subjectId, String status, int round) {
        Course course = new Course();
        course.setTeacherId(teacherId);
        course.setStudentId(studentId);
        course.setSubjectId(subjectId);
        course.setStatus(status);
        course.setRound(round);
        courseMapper.insert(course);
        assertNotNull(course.getId());
        return course;
    }

    private void insertPrice(long studentId, long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
    }

    @Test
    void listReturnsSeededChineseSubject() throws Exception {
        JsonNode data = getSubjects(1L, null);
        assertEquals(1, data.size());
        JsonNode chinese = data.get(0);
        assertTrue(chinese.get("id").asLong() > 0);
        assertEquals("语文", chinese.get("name").asText());
        assertTrue(chinese.get("enabled").asBoolean());
        assertEquals(1, chinese.get("sortOrder").asInt());
        assertEquals(0, chinese.get("studentCount").asInt());
        assertTrue(chinese.get("priceMin").isNull(), "无数据时 priceMin 应为 null");
        assertTrue(chinese.get("priceMax").isNull(), "无数据时 priceMax 应为 null");
    }

    @Test
    void enabledOnlyFilterAndOrdering() throws Exception {
        insertSubject("数学", false, 0);
        insertSubject("英语", true, 2);
        insertSubject("美术", true, 2);

        // 默认 enabledOnly=false：含停用学科，按 sortOrder ASC, id ASC
        JsonNode all = getSubjects(1L, null);
        assertEquals(List.of("数学", "语文", "英语", "美术"), names(all));

        JsonNode allExplicitFalse = getSubjects(1L, "enabledOnly=false");
        assertEquals(List.of("数学", "语文", "英语", "美术"), names(allExplicitFalse));

        // enabledOnly=true：过滤停用学科，仍按 sortOrder, id 排序
        JsonNode enabledOnly = getSubjects(1L, "enabledOnly=true");
        assertEquals(List.of("语文", "英语", "美术"), names(enabledOnly));
        assertTrue(enabledOnly.get(0).get("enabled").asBoolean());
        assertTrue(enabledOnly.get(1).get("enabled").asBoolean());
        assertTrue(enabledOnly.get(2).get("enabled").asBoolean());
    }

    @Test
    void studentCountAndPriceRangeScopedToCurrentTeacherActiveOrPausedStudents() throws Exception {
        long teacherA = 101L;
        long teacherB = 102L;
        long chineseId = seedChinese().getId();
        long mathId = insertSubject("数学", true, 2).getId();

        // A1：语文有一轮已结课旧课程 + 一轮在读新课程（按人数去重只计 1 人）；数学在读
        Student a1 = insertStudent("A1", "ACTIVE");
        insertCourse(teacherA, a1.getId(), chineseId, "CLOSED", 1);
        insertCourse(teacherA, a1.getId(), chineseId, "ACTIVE", 2);
        insertCourse(teacherA, a1.getId(), mathId, "ACTIVE", 1);
        insertPrice(a1.getId(), chineseId, 20000);
        insertPrice(a1.getId(), mathId, 15000);

        // A2：暂停，课程仍 ACTIVE
        Student a2 = insertStudent("A2", "PAUSED");
        insertCourse(teacherA, a2.getId(), chineseId, "ACTIVE", 1);
        insertPrice(a2.getId(), chineseId, 25000);

        // A3 结课 / A4 退课：学生状态不在读/暂停，不计入人数与单价
        Student a3 = insertStudent("A3", "CLOSED");
        insertCourse(teacherA, a3.getId(), chineseId, "ACTIVE", 1);
        insertPrice(a3.getId(), chineseId, 10000);
        Student a4 = insertStudent("A4", "WITHDRAWN");
        insertCourse(teacherA, a4.getId(), chineseId, "ACTIVE", 1);
        insertPrice(a4.getId(), chineseId, 12000);

        // A5：在读但缺少语文收费标准 → 计入人数，不影响单价区间
        Student a5 = insertStudent("A5", "ACTIVE");
        insertCourse(teacherA, a5.getId(), chineseId, "ACTIVE", 1);

        // 教师 B 的在读学生，不应影响教师 A 的统计
        Student b1 = insertStudent("B1", "ACTIVE");
        insertCourse(teacherB, b1.getId(), chineseId, "ACTIVE", 1);
        insertPrice(b1.getId(), chineseId, 9900);

        JsonNode listA = getSubjects(teacherA, null);
        assertEquals(2, listA.size());

        JsonNode chineseA = findByName(listA, "语文");
        assertEquals(3, chineseA.get("studentCount").asInt(), "A1/A2/A5 三人");
        assertEquals(20000, chineseA.get("priceMin").asInt());
        assertEquals(25000, chineseA.get("priceMax").asInt());

        JsonNode mathA = findByName(listA, "数学");
        assertEquals(1, mathA.get("studentCount").asInt());
        assertEquals(15000, mathA.get("priceMin").asInt());
        assertEquals(15000, mathA.get("priceMax").asInt());

        JsonNode listB = getSubjects(teacherB, null);
        JsonNode chineseB = findByName(listB, "语文");
        assertEquals(1, chineseB.get("studentCount").asInt());
        assertEquals(9900, chineseB.get("priceMin").asInt());
        assertEquals(9900, chineseB.get("priceMax").asInt());

        JsonNode mathB = findByName(listB, "数学");
        assertEquals(0, mathB.get("studentCount").asInt());
        assertTrue(mathB.get("priceMin").isNull());
        assertTrue(mathB.get("priceMax").isNull());
    }

    @Test
    void reserveLookupMethodsReturn40401And42201() {
        Subject chinese = seedChinese();
        Subject disabled = insertSubject("停用学科", false, 9);

        Subject existing = subjectService.getExistingOrThrow(chinese.getId());
        assertEquals("语文", existing.getName());

        BizException notFound = assertThrows(BizException.class,
                () -> subjectService.getExistingOrThrow(999999L));
        assertEquals(ErrorCode.NOT_FOUND, notFound.getErrorCode());
        assertEquals(40401, notFound.getErrorCode().getCode());

        Subject enabled = subjectService.getEnabledOrThrow(chinese.getId());
        assertEquals("语文", enabled.getName());

        BizException disabledEx = assertThrows(BizException.class,
                () -> subjectService.getEnabledOrThrow(disabled.getId()));
        assertEquals(ErrorCode.STATE_NOT_ALLOWED, disabledEx.getErrorCode());
        assertEquals(42201, disabledEx.getErrorCode().getCode());

        BizException missingEnabled = assertThrows(BizException.class,
                () -> subjectService.getEnabledOrThrow(999999L));
        assertEquals(ErrorCode.NOT_FOUND, missingEnabled.getErrorCode());
        assertEquals(40401, missingEnabled.getErrorCode().getCode());
    }

    @Test
    void noWriteEndpointsExposed() throws Exception {
        String auth = bearer(1L);

        mockMvc.perform(post("/api/subjects")
                        .header(HttpHeaders.AUTHORIZATION, auth)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"数学\"}"))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(put("/api/subjects/1")
                        .header(HttpHeaders.AUTHORIZATION, auth)
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"数学\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/subjects/1")
                        .header(HttpHeaders.AUTHORIZATION, auth)
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isNotFound());

        assertEquals(1L, subjectMapper.selectCount(null).longValue(), "学科数据不应被任何写请求修改");
    }

    @Test
    void requiresJwtAndRejectsInvalidEnabledOnly() throws Exception {
        mockMvc.perform(get("/api/subjects"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        mockMvc.perform(get("/api/subjects?enabledOnly=not-a-boolean")
                        .header(HttpHeaders.AUTHORIZATION, bearer(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
    }
}
