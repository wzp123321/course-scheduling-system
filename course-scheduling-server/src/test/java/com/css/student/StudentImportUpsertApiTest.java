package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学生批量导入（更新 + 查重）：按姓名+家长电话匹配，更新档案与单价/新增学科，并拦截文件内重复。
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class StudentImportUpsertApiTest extends StudentStateTestSupport {

    private Subject mathSubject() {
        Subject existing = subjectMapper.selectOne(new LambdaQueryWrapper<Subject>()
                .eq(Subject::getName, "数学"));
        return existing != null ? existing : seedSubject("数学", true, 2);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> price(long subjectId, int unitPrice) {
        return Map.of("subjectId", subjectId, "unitPrice", unitPrice);
    }

    @Test
    void updatesMatchedStudentCreatesNewAndRejectsDuplicateRows() throws Exception {
        long chinese = chineseId();
        Subject math = mathSubject();
        Student existing = createStudentWithCourse(TEACHER_A, "张伟", "ACTIVE", chinese, 20000);
        existing.setParentPhone("13800138000");
        studentMapper.updateById(existing);

        List<Map<String, Object>> rows = List.of(
                Map.of("name", "张伟", "gender", "MALE", "gradeCode", "SENIOR_2",
                        "parentName", "张父", "parentPhone", "13800138000", "school", "新学校",
                        "address", "浙江省杭州市西湖区文三路100号", "remark", "导入更新",
                        "prices", List.of(price(chinese, 21000), price(math.getId(), 18000))),
                Map.of("name", "李四", "gradeCode", "SENIOR_1", "parentPhone", "13900139000",
                        "address", "北京市海淀区中关村大街1号",
                        "prices", List.of(price(chinese, 20000))),
                Map.of("name", "李四", "gradeCode", "SENIOR_1", "parentPhone", "13900139000",
                        "address", "北京市海淀区中关村大街1号",
                        "prices", List.of(price(chinese, 20000))),
                Map.of("name", "王五", "gradeCode", "SENIOR_1", "parentPhone", "13700137000",
                        "address", "示例地址",
                        "prices", List.of(price(chinese, 20000)))
        );

        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/import-upsert", Map.of("rows", rows), SOURCE));

        assertEquals(4, data.path("total").asInt());
        assertEquals(1, data.path("created").asInt());
        assertEquals(1, data.path("updated").asInt());
        assertEquals(2, data.path("failed").asInt());
        assertEquals(4, data.path("errors").get(0).path("row").asInt());
        assertTrue(data.path("errors").get(0).path("message").asText().contains("文件内重复"));
        assertEquals(5, data.path("errors").get(1).path("row").asInt());
        assertTrue(data.path("errors").get(1).path("message").asText().contains("无法解析出省市区"));
        assertEquals(0, studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getName, "王五")));

        Student reloaded = studentMapper.selectById(existing.getId());
        assertEquals("SENIOR_2", reloaded.getGradeCode());
        assertEquals("新学校", reloaded.getSchool());
        assertEquals("330000", reloaded.getProvinceCode());
        assertEquals("浙江省", reloaded.getProvinceName());
        assertEquals("330100", reloaded.getCityCode());
        assertEquals("杭州市", reloaded.getCityName());
        assertEquals("330106", reloaded.getDistrictCode());
        assertEquals("西湖区", reloaded.getDistrictName());
        List<StudentPrice> prices = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, existing.getId()));
        assertEquals(2, prices.size());
        assertTrue(prices.stream().anyMatch(p -> p.getSubjectId() == chinese && p.getUnitPrice() == 21000));
        assertTrue(prices.stream().anyMatch(p -> p.getSubjectId().equals(math.getId()) && p.getUnitPrice() == 18000));
        assertEquals(1, courseMapper.selectCount(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, existing.getId()).eq(Course::getSubjectId, math.getId())));
        assertEquals(1, studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getName, "李四")));
    }

    @Test
    void doesNotMatchStudentOfAnotherTeacher() throws Exception {
        Subject math = mathSubject();
        Student other = createStudentWithCourse(TEACHER_B, "王五", "ACTIVE", math.getId(), 18000);
        other.setParentPhone("13700137000");
        studentMapper.updateById(other);

        List<Map<String, Object>> rows = List.of(
                Map.of("name", "王五", "gradeCode", "SENIOR_1", "parentPhone", "13700137000",
                        "address", "浙江省杭州市西湖区文三路100号",
                        "prices", List.of(price(chineseId(), 20000)))
        );
        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/import-upsert", Map.of("rows", rows), SOURCE));

        assertEquals(1, data.path("created").asInt());
        assertEquals(0, data.path("updated").asInt());
        assertEquals(2, studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getName, "王五")));
    }
}
