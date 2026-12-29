package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.auth.mapper.TeacherMapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.OperationLog;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.support.AbstractApiTest;
import com.css.support.TestAuthFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学生档案接口集成测试（tasks 3.2 / api-contract.md §5.1–§5.5）：
 * <ul>
 *   <li>建档：事务内生成 round=1 ACTIVE 课程 + 分学科 student_price + 学生 ACTIVE，返回 StudentDetailVO，且不写操作记录；</li>
 *   <li>列表：仅当前教师名下（course.teacher_id）、姓名模糊/年级/状态筛选、分页形状 {list,total,page,size}、id DESC；</li>
 *   <li>编辑：只改档案字段（状态/单价/课程不动），任意状态可编辑；</li>
 *   <li>详情：档案 + 收费标准 + 课程 + 活课次实时汇总（不含 operationLogs）；</li>
 *   <li>改单价：仅更新 student_price，不改已生成收费单快照；</li>
 *   <li>校验/错误码：40001 fieldErrors、40902 重复学科、40401 不存在/跨教师同文案、42201 学科停用、40003 缺来源端、401+40101 无令牌。</li>
 * </ul>
 */
@Transactional
class StudentApiTest extends AbstractApiTest {

    private static final long TEACHER_A = 301L;
    private static final long TEACHER_B = 302L;
    private static final long MISSING_ID = 999999L;
    private static final String SOURCE = "web-admin";

    @Autowired
    private StudentMapper studentMapper;

    @Autowired
    private StudentPriceMapper studentPriceMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private SubjectMapper subjectMapper;

    @Autowired
    private LessonMapper lessonMapper;

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Autowired
    private BillMapper billMapper;

    @Autowired
    private BillItemMapper billItemMapper;

    @Autowired
    private TeacherMapper teacherMapper;

    // ------------------------------------------------------------------ helpers

    private String bearer(long teacherId) {
        TestAuthFixtures.ensureTeacher(teacherMapper, teacherId);
        return "Bearer " + jwtTokenProvider.generate(teacherId, "1370000" + teacherId);
    }

    private JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult postStudent(long teacherId, String json, String sourceClient) throws Exception {
        MockHttpServletRequestBuilder builder = post("/api/students/create")
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.getBytes(StandardCharsets.UTF_8));
        if (sourceClient != null) {
            builder.header("X-Source-Client", sourceClient);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    private MvcResult putJson(long teacherId, String path, Object body, String sourceClient) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        if (sourceClient != null) {
            builder.header("X-Source-Client", sourceClient);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }

    private MvcResult putJson(long teacherId, String path, Object body) throws Exception {
        return putJson(teacherId, path, body, SOURCE);
    }

    private JsonNode getStudents(long teacherId, String... params) throws Exception {
        MockHttpServletRequestBuilder builder = post("/api/students")
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", SOURCE);
        for (int i = 0; i + 1 < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        MvcResult result = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
        return jsonOf(result);
    }

    private JsonNode listStudents(long teacherId, String... params) throws Exception {
        JsonNode root = getStudents(teacherId, params);
        assertEquals(0, root.get("code").asInt(), "列表应成功: " + root);
        return root.get("data");
    }

    private JsonNode getDetail(long teacherId, long studentId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/students/" + studentId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andReturn();
        return jsonOf(result);
    }

    private long chineseId() {
        Subject subject = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>().eq(Subject::getName, "语文"));
        assertNotNull(subject, "V2 种子应存在语文");
        return subject.getId();
    }

    private Subject seedSubject(String name, boolean enabled, int sortOrder) {
        Subject subject = new Subject();
        subject.setName(name);
        subject.setEnabled(enabled);
        subject.setSortOrder(sortOrder);
        subjectMapper.insert(subject);
        assertNotNull(subject.getId());
        return subject;
    }

    private Map<String, Object> priceItem(Long subjectId, Integer unitPrice) {
        Map<String, Object> item = new LinkedHashMap<>();
        if (subjectId != null) {
            item.put("subjectId", subjectId);
        }
        if (unitPrice != null) {
            item.put("unitPrice", unitPrice);
        }
        return item;
    }

    private Map<String, Object> baseCreateBody(String name, String grade, long subjectId, int unitPrice) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("gradeCode", gradeCodeOf(grade));
        body.put("prices", List.of(priceItem(subjectId, unitPrice)));
        return body;
    }

    private JsonNode createOk(long teacherId, String name, String grade, long subjectId, int unitPrice) throws Exception {
        MvcResult result = postStudent(teacherId,
                objectMapper.writeValueAsString(baseCreateBody(name, grade, subjectId, unitPrice)), SOURCE);
        JsonNode root = jsonOf(result);
        assertEquals(0, root.get("code").asInt(), "建档应成功: " + root);
        return root.get("data");
    }

    private Map<String, Object> validUpdateBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "合法名字");
        body.put("gender", "MALE");
        body.put("gradeCode", "SENIOR_1");
        body.put("address", "");
        body.put("parentName", "");
        body.put("parentPhone", "13800138000");
        body.put("school", "");
        body.put("remark", "");
        return body;
    }

    private List<String> fieldsOf(JsonNode root) {
        List<String> fields = new ArrayList<>();
        for (JsonNode error : root.path("data").path("fieldErrors")) {
            fields.add(error.path("field").asText());
        }
        return fields;
    }

    private List<Long> idsOf(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : array) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private List<String> propertyNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private Student insertStudentDirect(String name, String gender, String grade, String status) {
        Student student = new Student();
        student.setName(name);
        student.setGender(gender);
        student.setGradeCode(gradeCodeOf(grade));
        student.setAddress("");
        student.setParentName("");
        student.setParentPhone("");
        student.setSchool("");
        student.setRemark("");
        student.setStatus(status);
        studentMapper.insert(student);
        assertNotNull(student.getId());
        return student;
    }

    private static String gradeCodeOf(String label) {
        return switch (label) {
            case "一年级" -> "PRIMARY_1";
            case "二年级" -> "PRIMARY_2";
            case "三年级" -> "PRIMARY_3";
            case "四年级" -> "PRIMARY_4";
            case "五年级" -> "PRIMARY_5";
            case "六年级" -> "PRIMARY_6";
            case "初一", "七年级" -> "JUNIOR_1";
            case "初二", "八年级" -> "JUNIOR_2";
            case "初三", "九年级" -> "JUNIOR_3";
            case "高一" -> "SENIOR_1";
            case "高二" -> "SENIOR_2";
            case "高三" -> "SENIOR_3";
            default -> label;
        };
    }

    private Course insertCourseDirect(long teacherId, long studentId, long subjectId, String status, int round) {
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

    private void insertPriceDirect(long studentId, long subjectId, int unitPrice) {
        StudentPrice price = new StudentPrice();
        price.setStudentId(studentId);
        price.setSubjectId(subjectId);
        price.setUnitPrice(unitPrice);
        studentPriceMapper.insert(price);
    }

    private Lesson insertLesson(long teacherId, long studentId, long courseId, String status,
                                boolean pausedPending, LocalDate lessonDate, String belongMonth) {
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(studentId);
        lesson.setCourseId(courseId);
        lesson.setLessonDate(lessonDate);
        lesson.setSlotName("上午");
        lesson.setSlotStart(LocalTime.of(9, 0));
        lesson.setSlotEnd(LocalTime.of(10, 0));
        lesson.setPlannedMinutes(60);
        boolean partial = "PARTIAL".equals(status);
        Integer actualMinutes = "COMPLETED".equals(status) ? Integer.valueOf(60)
                : (partial ? Integer.valueOf(20) : null);
        lesson.setActualMinutes(actualMinutes);
        lesson.setShortMinutes(partial ? 40 : 0);
        lesson.setStatus(status);
        lesson.setOriginType("NEW");
        lesson.setPausedPending(pausedPending);
        lesson.setDeductionState(partial ? "PENDING" : null);
        lesson.setDeductionAmount(partial ? 10000 : 0);
        lesson.setRemark("");
        lesson.setBelongMonth(belongMonth);
        lessonMapper.insert(lesson);
        assertNotNull(lesson.getId());
        return lesson;
    }

    private void assertCreateInvalid(String json, String expectedField) throws Exception {
        MvcResult result = postStudent(TEACHER_A, json, SOURCE);
        JsonNode root = jsonOf(result);
        assertEquals(40001, root.get("code").asInt(), "应返回 40001: " + json + " → " + root);
        assertTrue(fieldsOf(root).contains(expectedField),
                "fieldErrors 应含 " + expectedField + "，实际 " + fieldsOf(root));
    }

    private void assertUpdateInvalid(long studentId, Map<String, Object> body, String expectedField) throws Exception {
        JsonNode root = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/update", body));
        assertEquals(40001, root.get("code").asInt(), "应返回 40001: " + root);
        assertTrue(fieldsOf(root).contains(expectedField),
                "fieldErrors 应含 " + expectedField + "，实际 " + fieldsOf(root));
    }

    private void assertPriceInvalid(long studentId, long subjectId, String json, String expectedField) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/students/" + studentId + "/prices/" + subjectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = jsonOf(result);
        assertEquals(40001, root.get("code").asInt(), "应返回 40001: " + json + " → " + root);
        assertTrue(fieldsOf(root).contains(expectedField),
                "fieldErrors 应含 " + expectedField + "，实际 " + fieldsOf(root));
    }

    // ------------------------------------------------------------------ 建档

    @Test
    void createPersistsStudentPricesAndRoundOneActiveCourse() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "张伟");
        body.put("gender", "MALE");
        body.put("gradeCode", "SENIOR_1");
        body.put("address", "阳光小区 3 栋");
        body.put("parentName", "张先生");
        body.put("parentPhone", "13800138000");
        body.put("school", "市一中");
        body.put("remark", "试听后报名");
        body.put("prices", List.of(priceItem(chineseId, 20000), priceItem(mathId, 15000)));

        JsonNode root = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(body), SOURCE));
        assertEquals(0, root.get("code").asInt(), root.toString());
        JsonNode data = root.get("data");
        long studentId = data.get("id").asLong();
        assertTrue(studentId > 0);

        // 档案字段
        assertEquals("张伟", data.get("name").asText());
        assertEquals("MALE", data.get("gender").asText());
        assertEquals("男", data.get("genderLabel").asText());
        assertEquals("SENIOR_1", data.get("gradeCode").asText());
        assertEquals("高一", data.get("gradeLabel").asText());
        assertEquals("ACTIVE", data.get("status").asText());
        assertEquals("在读", data.get("statusLabel").asText());
        assertEquals("阳光小区 3 栋", data.get("address").asText());
        assertEquals("张先生", data.get("parentName").asText());
        assertEquals("13800138000", data.get("parentPhone").asText());
        assertEquals("市一中", data.get("school").asText());
        assertEquals("试听后报名", data.get("remark").asText());
        String dateTimePattern = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";
        assertTrue(data.get("createdAt").asText().matches(dateTimePattern), "createdAt 格式");
        assertTrue(data.get("updatedAt").asText().matches(dateTimePattern), "updatedAt 格式");

        // 收费标准：按学科 sort_order（语文 1 → 数学 2），金额为分
        JsonNode prices = data.get("prices");
        assertEquals(2, prices.size());
        assertEquals(chineseId, prices.get(0).get("subjectId").asLong());
        assertEquals("语文", prices.get(0).get("subjectName").asText());
        assertEquals(20000, prices.get(0).get("unitPrice").asInt());
        assertEquals(mathId, prices.get(1).get("subjectId").asLong());
        assertEquals("数学", prices.get(1).get("subjectName").asText());
        assertEquals(15000, prices.get(1).get("unitPrice").asInt());

        // 课程：每学科一条 round=1 ACTIVE
        JsonNode courses = data.get("courses");
        assertEquals(2, courses.size());
        assertEquals("语文", courses.get(0).get("subjectName").asText());
        assertEquals("数学", courses.get(1).get("subjectName").asText());
        List<Long> courseIds = new ArrayList<>();
        for (JsonNode course : courses) {
            assertTrue(course.get("id").asLong() > 0);
            assertEquals("ACTIVE", course.get("status").asText());
            assertEquals("在读", course.get("statusLabel").asText());
            assertEquals(1, course.get("round").asInt());
            assertTrue(course.get("createdAt").asText().matches(dateTimePattern));
            courseIds.add(course.get("id").asLong());
        }

        // 汇总全 0；详情不内嵌操作记录
        JsonNode summary = data.get("summary");
        assertEquals(0, summary.get("taughtCount").asInt());
        assertEquals(0, summary.get("completedCount").asInt());
        assertEquals(0, summary.get("partialCount").asInt());
        assertEquals(0, summary.get("pendingCount").asInt());
        assertEquals(0, summary.get("pausedPendingCount").asInt());
        assertEquals(0, summary.get("deferredPendingCount").asInt());
        assertEquals(0, summary.get("liveLessonCount").asInt());
        assertNull(data.get("operationLogs"));

        // 契约 §5.2：建档不写操作记录
        assertEquals(0L, operationLogMapper.selectCount(
                new LambdaQueryWrapper<OperationLog>().eq(OperationLog::getStudentId, studentId)));

        // DB 落库核对
        Student saved = studentMapper.selectById(studentId);
        assertNotNull(saved);
        assertEquals("ACTIVE", saved.getStatus());
        assertEquals("MALE", saved.getGender());
        assertEquals("张伟", saved.getName());

        List<StudentPrice> pricesDb = studentPriceMapper.selectList(
                new LambdaQueryWrapper<StudentPrice>().eq(StudentPrice::getStudentId, studentId).orderByAsc(StudentPrice::getId));
        assertEquals(2, pricesDb.size());
        assertEquals(Integer.valueOf(20000), pricesDb.get(0).getUnitPrice());
        assertEquals(Integer.valueOf(15000), pricesDb.get(1).getUnitPrice());

        List<Course> coursesDb = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId).orderByAsc(Course::getId));
        assertEquals(2, coursesDb.size());
        assertEquals(courseIds, coursesDb.stream().map(Course::getId).toList(), "返回课程 ID 应与落库一致");
        for (Course course : coursesDb) {
            assertEquals(Long.valueOf(TEACHER_A), course.getTeacherId());
            assertEquals("ACTIVE", course.getStatus());
            assertEquals(Integer.valueOf(1), course.getRound());
        }
    }

    @Test
    void createMinimalFieldsDefaultsToEmptyStringsAndHandlesGender() throws Exception {
        long chineseId = chineseId();

        // 仅必填字段：可选字段为 null → 落库空串
        JsonNode data = createOk(TEACHER_A, "李雷", "初三", chineseId, 18000);
        assertEquals("", data.get("gender").asText());
        assertEquals("", data.get("genderLabel").asText());
        assertEquals("", data.get("address").asText());
        assertEquals("", data.get("parentName").asText());
        assertEquals("", data.get("parentPhone").asText());
        assertEquals("", data.get("school").asText());
        assertEquals("", data.get("remark").asText());
        assertEquals(1, data.get("prices").size());
        assertEquals(1, data.get("courses").size());
        Student saved = studentMapper.selectById(data.get("id").asLong());
        assertEquals("", saved.getGender());
        assertEquals("", saved.getAddress());
        assertEquals("", saved.getParentName());
        assertEquals("", saved.getParentPhone());
        assertEquals("", saved.getSchool());
        assertEquals("", saved.getRemark());

        // gender=UNKNOWN 合法；gender="" 视为未填
        Map<String, Object> unknownBody = baseCreateBody("韩梅梅", "初二", chineseId, 16000);
        unknownBody.put("gender", "UNKNOWN");
        JsonNode unknownRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(unknownBody), SOURCE));
        assertEquals(0, unknownRoot.get("code").asInt(), unknownRoot.toString());
        assertEquals("UNKNOWN", unknownRoot.get("data").get("gender").asText());
        assertEquals("未知", unknownRoot.get("data").get("genderLabel").asText());

        Map<String, Object> emptyGenderBody = baseCreateBody("林涛", "初一", chineseId, 17000);
        emptyGenderBody.put("gender", "");
        JsonNode emptyGenderRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(emptyGenderBody), SOURCE));
        assertEquals(0, emptyGenderRoot.get("code").asInt(), emptyGenderRoot.toString());
        assertEquals("", emptyGenderRoot.get("data").get("gender").asText());
    }

    @Test
    void createRejectsInvalidFieldsWith40001FieldErrors() throws Exception {
        long chineseId = chineseId();
        Map<String, Object> body;

        // name：缺失 / 空白 / 21 字符
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.remove("name");
        assertCreateInvalid(objectMapper.writeValueAsString(body), "name");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("name", "   ");
        assertCreateInvalid(objectMapper.writeValueAsString(body), "name");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("name", "张".repeat(21));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "name");

        // grade：缺失 / 空白 / 11 字符
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.remove("gradeCode");
        assertCreateInvalid(objectMapper.writeValueAsString(body), "gradeCode");

        body = baseCreateBody("张伟", " ", chineseId, 20000);
        assertCreateInvalid(objectMapper.writeValueAsString(body), "gradeCode");

        body = baseCreateBody("张伟", "高".repeat(11), chineseId, 20000);
        assertCreateInvalid(objectMapper.writeValueAsString(body), "gradeCode");

        // 可选字段超长
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("address", "址".repeat(61));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "address");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("parentName", "长".repeat(21));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "parentName");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("school", "校".repeat(31));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "school");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("remark", "注".repeat(101));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "remark");

        // parentPhone 非空须 ^1\d{10}$
        for (String badPhone : List.of("12345", "1380013800a", "23800138000", "138001380000", "138 0013 8000")) {
            body = baseCreateBody("张伟", "高一", chineseId, 20000);
            body.put("parentPhone", badPhone);
            assertCreateInvalid(objectMapper.writeValueAsString(body), "parentPhone");
        }

        // gender 非法 code
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("gender", "男");
        assertCreateInvalid(objectMapper.writeValueAsString(body), "gender");

        // prices 缺失 / 空数组
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.remove("prices");
        assertCreateInvalid(objectMapper.writeValueAsString(body), "prices");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("prices", List.of());
        assertCreateInvalid(objectMapper.writeValueAsString(body), "prices");

        // prices 项字段缺失
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("prices", List.of(priceItem(null, 20000)));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "prices[0].subjectId");

        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("prices", List.of(priceItem(chineseId, null)));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "prices[0].unitPrice");

        // unitPrice 范围：1 ≤ unitPrice ≤ 9999900
        for (int badPrice : List.of(0, -1, -20000, 9999901)) {
            body = baseCreateBody("张伟", "高一", chineseId, 20000);
            body.put("prices", List.of(priceItem(chineseId, badPrice)));
            assertCreateInvalid(objectMapper.writeValueAsString(body), "prices[0].unitPrice");
        }

        // 第二项非法 → prices[1].unitPrice
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("prices", List.of(priceItem(chineseId, 20000), priceItem(chineseId, 0)));
        assertCreateInvalid(objectMapper.writeValueAsString(body), "prices[1].unitPrice");

        // prices 含 null 项（容器元素约束的字段路径可能带容器节点后缀，按前缀断言）
        List<Map<String, Object>> withNull = new ArrayList<>();
        withNull.add(null);
        body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("prices", withNull);
        JsonNode nullItemRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(body), SOURCE));
        assertEquals(40001, nullItemRoot.get("code").asInt(), nullItemRoot.toString());
        assertTrue(fieldsOf(nullItemRoot).stream().anyMatch(f -> f.startsWith("prices[0]")),
                "fieldErrors 应指向 prices[0]，实际 " + fieldsOf(nullItemRoot));

        // 全部非法请求不留任何数据
        assertEquals(0L, studentMapper.selectCount(null));
        assertEquals(0L, studentPriceMapper.selectCount(null));
        assertEquals(0L, courseMapper.selectCount(null));
        assertEquals(0L, operationLogMapper.selectCount(null));
    }

    @Test
    void createRejectsDuplicateSubjectPriceWith40902() throws Exception {
        long chineseId = chineseId();
        Map<String, Object> body = baseCreateBody("王芳", "高一", chineseId, 20000);
        body.put("prices", List.of(priceItem(chineseId, 20000), priceItem(chineseId, 22000)));

        JsonNode root = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(body), SOURCE));
        assertEquals(40902, root.get("code").asInt(), root.toString());
        assertEquals("同一学生同一学科收费标准重复", root.get("message").asText(), "重复学科收费标准 → 40902（契约 §5.2）");
        assertTrue(root.get("data").isNull());

        assertEquals(0L, studentMapper.selectCount(null));
        assertEquals(0L, studentPriceMapper.selectCount(null));
        assertEquals(0L, courseMapper.selectCount(null));
    }

    @Test
    void createRejectsMissingOrDisabledSubjectAtomically() throws Exception {
        long chineseId = chineseId();
        Subject disabled = seedSubject("停用学科", false, 9);

        // 学科不存在 → 40401
        Map<String, Object> missingBody = baseCreateBody("甲", "高一", MISSING_ID, 20000);
        JsonNode missingRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(missingBody), SOURCE));
        assertEquals(40401, missingRoot.get("code").asInt(), missingRoot.toString());

        // 学科已停用 → 42201
        Map<String, Object> disabledBody = baseCreateBody("乙", "高一", disabled.getId(), 20000);
        JsonNode disabledRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(disabledBody), SOURCE));
        assertEquals(42201, disabledRoot.get("code").asInt(), disabledRoot.toString());

        // 混合合法 + 不存在学科：整单原子回滚（学生/价格/课程均不残留）
        Map<String, Object> mixedBody = baseCreateBody("丙", "高一", chineseId, 20000);
        mixedBody.put("prices", List.of(priceItem(chineseId, 20000), priceItem(MISSING_ID, 15000)));
        JsonNode mixedRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(mixedBody), SOURCE));
        assertEquals(40401, mixedRoot.get("code").asInt(), mixedRoot.toString());

        assertEquals(0L, studentMapper.selectCount(null));
        assertEquals(0L, studentPriceMapper.selectCount(null));
        assertEquals(0L, courseMapper.selectCount(null));
    }

    @Test
    void createRequiresJwtAndSourceClientHeader() throws Exception {
        long chineseId = chineseId();
        String json = objectMapper.writeValueAsString(baseCreateBody("测试学生", "高一", chineseId, 20000));

        // 无令牌 → HTTP 401 + 40101
        mockMvc.perform(post("/api/students/create")
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 缺 X-Source-Client → 200 + 40003
        JsonNode missingSource = jsonOf(postStudent(TEACHER_A, json, null));
        assertEquals(40003, missingSource.get("code").asInt(), missingSource.toString());

        // 非法来源端（system 不接受 / 未知）→ 40003
        assertEquals(40003, jsonOf(postStudent(TEACHER_A, json, "system")).get("code").asInt());
        assertEquals(40003, jsonOf(postStudent(TEACHER_A, json, "unknown-client")).get("code").asInt());

        // 合法来源端均通过
        JsonNode okAdmin = jsonOf(postStudent(TEACHER_A, json, "web-workbench"));
        assertEquals(0, okAdmin.get("code").asInt(), okAdmin.toString());
        Map<String, Object> second = baseCreateBody("测试学生2", "高一", chineseId, 20000);
        JsonNode okMini = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(second), "miniapp"));
        assertEquals(0, okMini.get("code").asInt(), okMini.toString());
    }

    // ------------------------------------------------------------------ 列表

    @Test
    void listFiltersByOwnershipKeywordGradeStatusAndPaginates() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();

        JsonNode zhangSan = createOk(TEACHER_A, "张三", "高一", chineseId, 20000);
        JsonNode zhangSi = createOk(TEACHER_A, "张四", "高二", chineseId, 21000);
        JsonNode liWu = createOk(TEACHER_A, "李五", "高一", mathId, 15000);
        JsonNode zhangLiuB = createOk(TEACHER_B, "张六", "高一", chineseId, 19000);

        // 直接造数：A 名下 PAUSED 学生「王暂停」，两门课程 + 两条收费（列表每人只出现一次，prices 两条）
        Student paused = insertStudentDirect("王暂停", "", "高一", "PAUSED");
        insertCourseDirect(TEACHER_A, paused.getId(), chineseId, "ACTIVE", 1);
        insertCourseDirect(TEACHER_A, paused.getId(), mathId, "ACTIVE", 1);
        insertPriceDirect(paused.getId(), chineseId, 23000);
        insertPriceDirect(paused.getId(), mathId, 14000);

        // 全量：仅 A 名下 4 人，id DESC，分页形状 {list,total,page,size}
        JsonNode all = listStudents(TEACHER_A);
        assertEquals(4, all.get("total").asInt());
        assertEquals(1, all.get("page").asInt());
        assertEquals(20, all.get("size").asInt());
        assertEquals(4, all.get("list").size());
        assertEquals(List.of("list", "total", "page", "size"), propertyNames(all));
        assertEquals(List.of(paused.getId(), liWu.get("id").asLong(),
                        zhangSi.get("id").asLong(), zhangSan.get("id").asLong()),
                idsOf(all.get("list")));
        assertFalse(idsOf(all.get("list")).contains(zhangLiuB.get("id").asLong()), "不应出现其他教师的学生");

        // 列表项字段形状（与契约 §5.1 StudentListItemVO 一致；不含 courses/summary/operationLogs）
        JsonNode first = all.get("list").get(0);
        assertEquals(List.of("id", "name", "gender", "genderLabel", "gradeCode", "gradeLabel", "status", "statusLabel",
                        "parentName", "parentPhone", "school", "address", "provinceCode", "provinceName",
                        "cityCode", "cityName", "districtCode", "districtName", "remark", "prices", "createdAt", "updatedAt"),
                propertyNames(first));
        assertEquals("王暂停", first.get("name").asText());
        assertEquals("PAUSED", first.get("status").asText());
        assertEquals("暂停", first.get("statusLabel").asText());
        assertEquals(2, first.get("prices").size());
        assertEquals("语文", first.get("prices").get(0).get("subjectName").asText());
        assertEquals(23000, first.get("prices").get(0).get("unitPrice").asInt());
        assertEquals("数学", first.get("prices").get(1).get("subjectName").asText());
        assertEquals(14000, first.get("prices").get(1).get("unitPrice").asInt());
        assertFalse(first.has("courses"));
        assertFalse(first.has("summary"));
        assertFalse(first.has("operationLogs"));

        // 李五：数学单价 15000、标签
        JsonNode liWuItem = all.get("list").get(1);
        assertEquals("李五", liWuItem.get("name").asText());
        assertEquals("ACTIVE", liWuItem.get("status").asText());
        assertEquals("在读", liWuItem.get("statusLabel").asText());
        assertEquals("", liWuItem.get("gender").asText());
        assertEquals("", liWuItem.get("genderLabel").asText());
        assertEquals(1, liWuItem.get("prices").size());
        assertEquals("数学", liWuItem.get("prices").get(0).get("subjectName").asText());
        assertEquals(15000, liWuItem.get("prices").get(0).get("unitPrice").asInt());

        // 姓名模糊搜索：A 名下「张」→ 张四、张三（id DESC）；B 名下只看到自己的张六
        JsonNode aZhang = listStudents(TEACHER_A, "keyword", "张");
        assertEquals(2, aZhang.get("total").asInt());
        assertEquals(List.of(zhangSi.get("id").asLong(), zhangSan.get("id").asLong()), idsOf(aZhang.get("list")));
        JsonNode bZhang = listStudents(TEACHER_B, "keyword", "张");
        assertEquals(1, bZhang.get("total").asInt());
        assertEquals(List.of(zhangLiuB.get("id").asLong()), idsOf(bZhang.get("list")));

        // 无匹配
        JsonNode none = listStudents(TEACHER_A, "keyword", "不存在的名字");
        assertEquals(0, none.get("total").asInt());
        assertEquals(0, none.get("list").size());

        // 年级筛选
        JsonNode grade1 = listStudents(TEACHER_A, "gradeCode", "SENIOR_1");
        assertEquals(3, grade1.get("total").asInt());
        assertEquals(List.of(paused.getId(), liWu.get("id").asLong(), zhangSan.get("id").asLong()),
                idsOf(grade1.get("list")));

        // 状态筛选
        JsonNode pausedOnly = listStudents(TEACHER_A, "status", "PAUSED");
        assertEquals(1, pausedOnly.get("total").asInt());
        assertEquals(List.of(paused.getId()), idsOf(pausedOnly.get("list")));

        JsonNode activeOnly = listStudents(TEACHER_A, "status", "ACTIVE");
        assertEquals(3, activeOnly.get("total").asInt());
        assertEquals(List.of(liWu.get("id").asLong(), zhangSi.get("id").asLong(), zhangSan.get("id").asLong()),
                idsOf(activeOnly.get("list")));

        JsonNode withdrawn = listStudents(TEACHER_A, "status", "WITHDRAWN");
        assertEquals(0, withdrawn.get("total").asInt());
        assertEquals(0, withdrawn.get("list").size());

        // 组合筛选
        JsonNode combo = listStudents(TEACHER_A, "keyword", "张", "gradeCode", "SENIOR_2");
        assertEquals(1, combo.get("total").asInt());
        assertEquals(List.of(zhangSi.get("id").asLong()), idsOf(combo.get("list")));

        JsonNode combo2 = listStudents(TEACHER_A, "keyword", "张", "gradeCode", "SENIOR_1", "status", "ACTIVE");
        assertEquals(1, combo2.get("total").asInt());
        assertEquals(List.of(zhangSan.get("id").asLong()), idsOf(combo2.get("list")));

        // 空串筛选参数等价于未传
        JsonNode blankParams = listStudents(TEACHER_A, "keyword", " ", "gradeCode", "", "status", "");
        assertEquals(4, blankParams.get("total").asInt());

        // 分页
        JsonNode page1 = listStudents(TEACHER_A, "page", "1", "size", "2");
        assertEquals(4, page1.get("total").asInt());
        assertEquals(1, page1.get("page").asInt());
        assertEquals(2, page1.get("size").asInt());
        assertEquals(List.of(paused.getId(), liWu.get("id").asLong()), idsOf(page1.get("list")));

        JsonNode page2 = listStudents(TEACHER_A, "page", "2", "size", "2");
        assertEquals(4, page2.get("total").asInt());
        assertEquals(2, page2.get("page").asInt());
        assertEquals(List.of(zhangSi.get("id").asLong(), zhangSan.get("id").asLong()), idsOf(page2.get("list")));

        JsonNode page3 = listStudents(TEACHER_A, "page", "3", "size", "2");
        assertEquals(4, page3.get("total").asInt());
        assertEquals(3, page3.get("page").asInt());
        assertEquals(0, page3.get("list").size());

        JsonNode pageFar = listStudents(TEACHER_A, "page", "99", "size", "2");
        assertEquals(4, pageFar.get("total").asInt());
        assertEquals(0, pageFar.get("list").size());

        // 非法查询参数 → 40001
        assertEquals(40001, getStudents(TEACHER_A, "page", "0").get("code").asInt());
        assertEquals(40001, getStudents(TEACHER_A, "size", "0").get("code").asInt());
        assertEquals(40001, getStudents(TEACHER_A, "size", "101").get("code").asInt());
        assertEquals(40001, getStudents(TEACHER_A, "status", "BAD_STATUS").get("code").asInt());
        JsonNode badPage = getStudents(TEACHER_A, "page", "abc");
        assertEquals(40001, badPage.get("code").asInt());
        assertEquals("status", fieldsOf(getStudents(TEACHER_A, "status", "BAD_STATUS")).get(0));
        assertEquals("page", fieldsOf(getStudents(TEACHER_A, "page", "0")).get(0));
        assertEquals("size", fieldsOf(getStudents(TEACHER_A, "size", "101")).get(0));
    }

    // ------------------------------------------------------------------ 编辑档案

    @Test
    void updateProfileOnlyTouchesProfileFields() throws Exception {
        long chineseId = chineseId();
        JsonNode created = createOk(TEACHER_A, "原名字", "初一", chineseId, 20000);
        long studentId = created.get("id").asLong();
        long courseId = created.get("courses").get(0).get("id").asLong();

        // 先改为暂停：验证任意状态可编辑，且编辑不会改变状态
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, studentId)
                .set(Student::getStatus, "PAUSED"));

        Map<String, Object> body = validUpdateBody();
        body.put("name", "新名字");
        body.put("gender", "FEMALE");
        body.put("gradeCode", "JUNIOR_2");
        body.put("address", "新地址 1 号");
        body.put("parentName", "新家长");
        body.put("parentPhone", "13900139000");
        body.put("school", "新学校");
        body.put("remark", "更新备注");
        // 契约 §5.3：请求不含状态字段、prices 不在此接口维护 → 均不生效
        body.put("status", "CLOSED");
        body.put("prices", List.of(priceItem(chineseId, 99999)));

        JsonNode root = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/update", body));
        assertEquals(0, root.get("code").asInt(), root.toString());
        JsonNode data = root.get("data");
        assertEquals("新名字", data.get("name").asText());
        assertEquals("FEMALE", data.get("gender").asText());
        assertEquals("女", data.get("genderLabel").asText());
        assertEquals("JUNIOR_2", data.get("gradeCode").asText());
        assertEquals("初二", data.get("gradeLabel").asText());
        assertEquals("新地址 1 号", data.get("address").asText());
        assertEquals("新家长", data.get("parentName").asText());
        assertEquals("13900139000", data.get("parentPhone").asText());
        assertEquals("新学校", data.get("school").asText());
        assertEquals("更新备注", data.get("remark").asText());
        assertEquals("PAUSED", data.get("status").asText(), "编辑不得改变状态");
        assertEquals("暂停", data.get("statusLabel").asText());
        assertEquals(20000, data.get("prices").get(0).get("unitPrice").asInt(), "编辑不得改变单价");
        assertEquals(courseId, data.get("courses").get(0).get("id").asLong());
        assertEquals(1, data.get("courses").get(0).get("round").asInt());
        assertEquals("ACTIVE", data.get("courses").get(0).get("status").asText());

        // DB 核对
        Student saved = studentMapper.selectById(studentId);
        assertEquals("PAUSED", saved.getStatus());
        assertEquals("新名字", saved.getName());
        assertEquals("FEMALE", saved.getGender());
        assertEquals("JUNIOR_2", saved.getGradeCode());
        assertEquals("新地址 1 号", saved.getAddress());
        assertEquals("新家长", saved.getParentName());
        assertEquals("13900139000", saved.getParentPhone());
        assertEquals("新学校", saved.getSchool());
        assertEquals("更新备注", saved.getRemark());

        StudentPrice price = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, chineseId));
        assertEquals(Integer.valueOf(20000), price.getUnitPrice(), "编辑档案不得改变收费标准");

        Course course = courseMapper.selectById(courseId);
        assertEquals("ACTIVE", course.getStatus());
        assertEquals(Integer.valueOf(1), course.getRound());

        // 编辑不写操作记录
        assertEquals(0L, operationLogMapper.selectCount(
                new LambdaQueryWrapper<OperationLog>().eq(OperationLog::getStudentId, studentId)));

        // 参数校验 40001
        Map<String, Object> invalid = validUpdateBody();
        invalid.put("name", "   ");
        assertUpdateInvalid(studentId, invalid, "name");

        invalid = validUpdateBody();
        invalid.remove("gradeCode");
        assertUpdateInvalid(studentId, invalid, "gradeCode");

        invalid = validUpdateBody();
        invalid.put("gradeCode", "UNKNOWN_GRADE");
        assertUpdateInvalid(studentId, invalid, "gradeCode");

        invalid = validUpdateBody();
        invalid.put("parentPhone", "12345");
        assertUpdateInvalid(studentId, invalid, "parentPhone");

        invalid = validUpdateBody();
        invalid.put("address", "址".repeat(61));
        assertUpdateInvalid(studentId, invalid, "address");

        invalid = validUpdateBody();
        invalid.put("parentName", "长".repeat(21));
        assertUpdateInvalid(studentId, invalid, "parentName");

        invalid = validUpdateBody();
        invalid.put("school", "校".repeat(31));
        assertUpdateInvalid(studentId, invalid, "school");

        invalid = validUpdateBody();
        invalid.put("remark", "注".repeat(101));
        assertUpdateInvalid(studentId, invalid, "remark");

        invalid = validUpdateBody();
        invalid.put("gender", "X");
        assertUpdateInvalid(studentId, invalid, "gender");

        // 非法请求不改数据
        assertEquals("新名字", studentMapper.selectById(studentId).getName());
        assertEquals("PAUSED", studentMapper.selectById(studentId).getStatus());

        // 归属：不存在 / 跨教师 → 40401 同文案，且不修改数据
        JsonNode missing = jsonOf(putJson(TEACHER_A, "/api/students/" + MISSING_ID + "/update", validUpdateBody()));
        assertEquals(40401, missing.get("code").asInt(), missing.toString());
        JsonNode cross = jsonOf(putJson(TEACHER_B, "/api/students/" + studentId + "/update", validUpdateBody()));
        assertEquals(40401, cross.get("code").asInt(), cross.toString());
        assertEquals(missing.get("message").asText(), cross.get("message").asText(), "跨教师与不存在同文案");
        assertEquals("新名字", studentMapper.selectById(studentId).getName());

        // 缺 X-Source-Client → 40003；无令牌 → HTTP 401 + 40101
        JsonNode noSource = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/update", validUpdateBody(), null));
        assertEquals(40003, noSource.get("code").asInt(), noSource.toString());

        mockMvc.perform(post("/api/students/" + studentId)
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateBody()).getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ------------------------------------------------------------------ 详情

    @Test
    void detailReturnsProfilePricesCoursesAndLiveLessonSummary() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();

        // prices 故意倒序传入（数学在前），返回应按学科 sort_order（语文在前）
        Map<String, Object> body = baseCreateBody("张伟", "高一", chineseId, 20000);
        body.put("gender", "MALE");
        body.put("address", "阳光小区 3 栋");
        body.put("parentName", "张先生");
        body.put("parentPhone", "13800138000");
        body.put("school", "市一中");
        body.put("remark", "");
        body.put("prices", List.of(priceItem(mathId, 15000), priceItem(chineseId, 20000)));
        JsonNode createdRoot = jsonOf(postStudent(TEACHER_A, objectMapper.writeValueAsString(body), SOURCE));
        assertEquals(0, createdRoot.get("code").asInt(), createdRoot.toString());
        long studentId = createdRoot.get("data").get("id").asLong();

        Course chineseCourse = courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, studentId).eq(Course::getSubjectId, chineseId));
        assertNotNull(chineseCourse);
        long courseId = chineseCourse.getId();

        // 活课次 6 条：PENDING ×2（1 条暂停待排）、COMPLETED ×2、PARTIAL ×1、DEFERRED_PENDING ×1
        insertLesson(TEACHER_A, studentId, courseId, "PENDING", false, LocalDate.of(2026, 12, 5), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "PENDING", true, LocalDate.of(2026, 12, 6), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "COMPLETED", false, LocalDate.of(2026, 12, 7), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "COMPLETED", false, LocalDate.of(2026, 12, 8), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "PARTIAL", false, LocalDate.of(2026, 12, 9), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "DEFERRED_PENDING", false, null, "2026-12");
        // 死记录 4 条：不计入汇总
        insertLesson(TEACHER_A, studentId, courseId, "LEAVE", false, LocalDate.of(2026, 12, 10), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "CANCELLED", false, LocalDate.of(2026, 12, 11), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "RESCHEDULED", false, LocalDate.of(2026, 12, 12), "2026-12");
        insertLesson(TEACHER_A, studentId, courseId, "DEFERRED_SCHEDULED", false, LocalDate.of(2026, 12, 13), "2026-12");
        // 其他学生 / 其他教师的活课次：不计入
        insertLesson(TEACHER_A, 987654321L, courseId, "COMPLETED", false, LocalDate.of(2026, 12, 14), "2026-12");
        insertLesson(TEACHER_B, studentId, courseId, "PENDING", false, LocalDate.of(2026, 12, 15), "2026-12");

        JsonNode root = getDetail(TEACHER_A, studentId);
        assertEquals(0, root.get("code").asInt(), root.toString());
        JsonNode data = root.get("data");
        String dateTimePattern = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";

        // 契约 §5.4 StudentDetailVO 字段齐全且无 operationLogs
        assertEquals(List.of("id", "name", "gender", "genderLabel", "gradeCode", "gradeLabel", "status", "statusLabel",
                        "parentName", "parentPhone", "school", "address", "provinceCode", "provinceName",
                        "cityCode", "cityName", "districtCode", "districtName", "remark", "prices", "courses",
                        "summary", "createdAt", "updatedAt"), propertyNames(data));
        assertEquals(studentId, data.get("id").asLong());
        assertEquals("张伟", data.get("name").asText());
        assertEquals("MALE", data.get("gender").asText());
        assertEquals("男", data.get("genderLabel").asText());
        assertEquals("SENIOR_1", data.get("gradeCode").asText());
        assertEquals("高一", data.get("gradeLabel").asText());
        assertEquals("ACTIVE", data.get("status").asText());
        assertEquals("在读", data.get("statusLabel").asText());
        assertEquals("张先生", data.get("parentName").asText());
        assertEquals("13800138000", data.get("parentPhone").asText());
        assertEquals("市一中", data.get("school").asText());
        assertEquals("阳光小区 3 栋", data.get("address").asText());
        assertEquals("", data.get("remark").asText());
        assertTrue(data.get("createdAt").asText().matches(dateTimePattern));
        assertTrue(data.get("updatedAt").asText().matches(dateTimePattern));
        assertNull(data.get("operationLogs"));

        // prices：按学科 sort_order 排序
        JsonNode prices = data.get("prices");
        assertEquals(2, prices.size());
        assertEquals(List.of("subjectId", "subjectName", "unitPrice"), propertyNames(prices.get(0)));
        assertEquals(chineseId, prices.get(0).get("subjectId").asLong());
        assertEquals("语文", prices.get(0).get("subjectName").asText());
        assertEquals(20000, prices.get(0).get("unitPrice").asInt());
        assertEquals(mathId, prices.get(1).get("subjectId").asLong());
        assertEquals("数学", prices.get(1).get("subjectName").asText());
        assertEquals(15000, prices.get(1).get("unitPrice").asInt());

        // courses：按学科 sort_order 排序，round=1 ACTIVE
        JsonNode courses = data.get("courses");
        assertEquals(2, courses.size());
        assertEquals(List.of("id", "subjectId", "subjectName", "status", "statusLabel", "round", "createdAt"),
                propertyNames(courses.get(0)));
        assertEquals("语文", courses.get(0).get("subjectName").asText());
        assertEquals(chineseId, courses.get(0).get("subjectId").asLong());
        assertEquals("数学", courses.get(1).get("subjectName").asText());
        assertEquals(mathId, courses.get(1).get("subjectId").asLong());
        for (JsonNode course : courses) {
            assertTrue(course.get("id").asLong() > 0);
            assertEquals("ACTIVE", course.get("status").asText());
            assertEquals("在读", course.get("statusLabel").asText());
            assertEquals(1, course.get("round").asInt());
            assertTrue(course.get("createdAt").asText().matches(dateTimePattern));
        }

        // summary：taught=COMPLETED+PARTIAL=3；pending 含暂停待排=2；live=6
        JsonNode summary = data.get("summary");
        assertEquals(List.of("taughtCount", "completedCount", "partialCount", "pendingCount",
                        "pausedPendingCount", "deferredPendingCount", "liveLessonCount"),
                propertyNames(summary));
        assertEquals(3, summary.get("taughtCount").asInt());
        assertEquals(2, summary.get("completedCount").asInt());
        assertEquals(1, summary.get("partialCount").asInt());
        assertEquals(2, summary.get("pendingCount").asInt());
        assertEquals(1, summary.get("pausedPendingCount").asInt());
        assertEquals(1, summary.get("deferredPendingCount").asInt());
        assertEquals(6, summary.get("liveLessonCount").asInt());
    }

    @Test
    void detailRejectsCrossTeacherAndMissingStudentWith40401() throws Exception {
        long chineseId = chineseId();
        long studentId = createOk(TEACHER_A, "张伟", "高一", chineseId, 20000).get("id").asLong();

        JsonNode missing = getDetail(TEACHER_A, MISSING_ID);
        assertEquals(40401, missing.get("code").asInt(), missing.toString());
        assertTrue(missing.get("data").isNull());

        JsonNode cross = getDetail(TEACHER_B, studentId);
        assertEquals(40401, cross.get("code").asInt(), cross.toString());
        assertEquals(missing.get("message").asText(), cross.get("message").asText(), "跨教师与不存在同文案");

        // 无令牌 → HTTP 401 + 40101
        mockMvc.perform(post("/api/students/" + studentId).header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(post("/api/students").header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ------------------------------------------------------------------ 改单价

    @Test
    void updatePriceUpdatesStudentPriceOnly() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        JsonNode created = createOk(TEACHER_A, "张伟", "高一", chineseId, 20000);
        long studentId = created.get("id").asLong();
        long courseId = created.get("courses").get(0).get("id").asLong();

        // 直接补数学收费与课程
        insertPriceDirect(studentId, mathId, 15000);
        insertCourseDirect(TEACHER_A, studentId, mathId, "ACTIVE", 1);

        // 已生成收费单快照（bill + bill_item.unit_price=20000）
        Bill bill = new Bill();
        bill.setTeacherId(TEACHER_A);
        bill.setStudentId(studentId);
        bill.setMonth("2026-12");
        bill.setTotalAmount(20000);
        bill.setStatus("UNPAID");
        bill.setRemark("");
        billMapper.insert(bill);
        BillItem billItem = new BillItem();
        billItem.setBillId(bill.getId());
        billItem.setSubjectId(chineseId);
        billItem.setItemType("NORMAL");
        billItem.setSourceMonth("2026-12");
        billItem.setLessonCount(1);
        billItem.setUnitPrice(20000);
        billItem.setSubtotal(20000);
        billItemMapper.insert(billItem);
        assertNotNull(bill.getId());
        assertNotNull(billItem.getId());

        JsonNode root = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 22000)));
        assertEquals(0, root.get("code").asInt(), root.toString());
        JsonNode data = root.get("data");
        assertEquals(List.of("subjectId", "subjectName", "unitPrice"), propertyNames(data));
        assertEquals(chineseId, data.get("subjectId").asLong());
        assertEquals("语文", data.get("subjectName").asText());
        assertEquals(22000, data.get("unitPrice").asInt());

        // 仅该生该学科单价更新；其他学科单价、课程、旧收费单快照均不变
        StudentPrice chinesePrice = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, chineseId));
        assertEquals(Integer.valueOf(22000), chinesePrice.getUnitPrice());
        StudentPrice mathPrice = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, mathId));
        assertEquals(Integer.valueOf(15000), mathPrice.getUnitPrice());

        BillItem savedItem = billItemMapper.selectById(billItem.getId());
        assertEquals(Integer.valueOf(20000), savedItem.getUnitPrice(), "已生成收费单单价快照不可改");
        assertEquals(Integer.valueOf(20000), savedItem.getSubtotal());
        assertEquals(Integer.valueOf(20000), billMapper.selectById(bill.getId()).getTotalAmount());

        Course savedCourse = courseMapper.selectById(courseId);
        assertEquals("ACTIVE", savedCourse.getStatus());
        assertEquals(Integer.valueOf(1), savedCourse.getRound());

        // 改价写 STUDENT_PRICE_UPDATE 操作记录，extra 记录原/新单价
        List<OperationLog> priceLogs = operationLogMapper.selectList(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getStudentId, studentId)
                .eq(OperationLog::getAction, "STUDENT_PRICE_UPDATE")
                .orderByAsc(OperationLog::getId));
        assertEquals(1, priceLogs.size());
        assertEquals("STUDENT", priceLogs.get(0).getObjectType());
        assertEquals(studentId, priceLogs.get(0).getObjectId());
        assertEquals("{\"originalUnitPrice\":20000,\"newUnitPrice\":22000}", priceLogs.get(0).getExtra());

        // 详情反映新单价
        JsonNode detail = getDetail(TEACHER_A, studentId).get("data");
        boolean found = false;
        for (JsonNode p : detail.get("prices")) {
            if (p.get("subjectId").asLong() == chineseId) {
                assertEquals(22000, p.get("unitPrice").asInt());
                found = true;
            }
        }
        assertTrue(found, "详情应包含语文学科收费");

        // 再次改价（含边界值）正常
        JsonNode again = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 25000)));
        assertEquals(0, again.get("code").asInt(), again.toString());
        assertEquals(25000, again.get("data").get("unitPrice").asInt());
        assertEquals(2L, operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getStudentId, studentId)
                .eq(OperationLog::getAction, "STUDENT_PRICE_UPDATE")));
    }

    @Test
    void updatePriceRejectsInvalidAmountMissingPriceAndCrossTeacher() throws Exception {
        long chineseId = chineseId();
        long englishId = seedSubject("英语", true, 3).getId();
        long studentId = createOk(TEACHER_A, "张伟", "高一", chineseId, 20000).get("id").asLong();

        // 非法金额 → 40001 fieldErrors.unitPrice
        assertPriceInvalid(studentId, chineseId, "{\"unitPrice\":0}", "unitPrice");
        assertPriceInvalid(studentId, chineseId, "{\"unitPrice\":-100}", "unitPrice");
        assertPriceInvalid(studentId, chineseId, "{\"unitPrice\":9999901}", "unitPrice");
        assertPriceInvalid(studentId, chineseId, "{}", "unitPrice");
        // 非法请求不改数据
        StudentPrice before = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, chineseId));
        assertEquals(Integer.valueOf(20000), before.getUnitPrice());

        // 合法边界值 1 与 9999900
        JsonNode min = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 1)));
        assertEquals(0, min.get("code").asInt(), min.toString());
        assertEquals(1, min.get("data").get("unitPrice").asInt());
        JsonNode max = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 9999900)));
        assertEquals(0, max.get("code").asInt(), max.toString());
        assertEquals(9999900, max.get("data").get("unitPrice").asInt());

        // 学科存在但该生无该学科收费记录 → 40401
        JsonNode noPrice = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + englishId,
                Map.of("unitPrice", 18000)));
        assertEquals(40401, noPrice.get("code").asInt(), noPrice.toString());

        // 学科不存在 → 40401
        JsonNode noSubject = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + MISSING_ID,
                Map.of("unitPrice", 18000)));
        assertEquals(40401, noSubject.get("code").asInt(), noSubject.toString());

        // 学生不存在 → 40401；跨教师 → 40401 且同文案
        JsonNode noStudent = jsonOf(putJson(TEACHER_A, "/api/students/" + MISSING_ID + "/prices/" + chineseId,
                Map.of("unitPrice", 18000)));
        assertEquals(40401, noStudent.get("code").asInt(), noStudent.toString());
        JsonNode cross = jsonOf(putJson(TEACHER_B, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 18000)));
        assertEquals(40401, cross.get("code").asInt(), cross.toString());
        assertEquals(noStudent.get("message").asText(), cross.get("message").asText(), "跨教师与不存在同文案");

        // 非法/越权请求后单价仍为最后一次合法值
        StudentPrice after = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, chineseId));
        assertEquals(Integer.valueOf(9999900), after.getUnitPrice());

        // 缺 X-Source-Client → 40003
        JsonNode noSource = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + chineseId,
                Map.of("unitPrice", 20000), null));
        assertEquals(40003, noSource.get("code").asInt(), noSource.toString());
        assertEquals(Integer.valueOf(9999900), studentPriceMapper.selectById(after.getId()).getUnitPrice());

        // 无令牌 → HTTP 401 + 40101
        mockMvc.perform(post("/api/students/" + studentId + "/prices/" + chineseId)
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"unitPrice\":20000}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 仅两次合法改价留痕，失败请求不写操作记录
        assertEquals(2L, operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getStudentId, studentId)
                .eq(OperationLog::getAction, "STUDENT_PRICE_UPDATE")));
    }

    @Test
    void updatePriceRejectsMissingCourseWith40401() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        long studentId = createOk(TEACHER_A, "张伟", "高一", chineseId, 20000).get("id").asLong();

        // 该生该学科有收费标准但无课程（数据不一致）→ 40401，且不改单价
        insertPriceDirect(studentId, mathId, 15000);
        JsonNode missingCourse = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + mathId,
                Map.of("unitPrice", 18000)));
        assertEquals(40401, missingCourse.get("code").asInt(), missingCourse.toString());

        StudentPrice price = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId).eq(StudentPrice::getSubjectId, mathId));
        assertNotNull(price);
        assertEquals(Integer.valueOf(15000), price.getUnitPrice(), "缺课程时不应更新单价");

        // 补上课程后同路径恢复合法
        insertCourseDirect(TEACHER_A, studentId, mathId, "ACTIVE", 1);
        JsonNode ok = jsonOf(putJson(TEACHER_A, "/api/students/" + studentId + "/prices/" + mathId,
                Map.of("unitPrice", 18000)));
        assertEquals(0, ok.get("code").asInt(), ok.toString());
        assertEquals(18000, ok.get("data").get("unitPrice").asInt());
    }

    // ------------------------------------------------------------------ 不重复映射操作记录端点

    @Test
    void operationLogsEndpointRemainsServedByCommonLog() throws Exception {
        long chineseId = chineseId();
        long studentId = createOk(TEACHER_A, "张伟", "高一", chineseId, 20000).get("id").asLong();

        MvcResult result = mockMvc.perform(post("/api/students/" + studentId + "/operation-logs").header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = jsonOf(result);
        assertEquals(0, root.get("code").asInt(), root.toString());
        JsonNode data = root.get("data");
        assertEquals(0, data.get("total").asInt());
        assertEquals(1, data.get("page").asInt());
        assertEquals(20, data.get("size").asInt());
        assertEquals(0, data.get("list").size());
    }
}
