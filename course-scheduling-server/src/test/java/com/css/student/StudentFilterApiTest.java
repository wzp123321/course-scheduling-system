package com.css.student;

import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学生列表增强筛选：按学科过滤时总数、分页与既有条件保持一致。
 */
@Transactional
class StudentFilterApiTest extends StudentStateTestSupport {

    @Test
    void filtersBySubjectWithAccurateTotalAndPagination() throws Exception {
        Subject math = seedSubject("数学", true, 2);
        Student chineseStudent = createStudentWithCourse(TEACHER_A, "语文学生", "ACTIVE", chineseId(), 20000);
        Student mathStudent = createStudentWithCourse(TEACHER_A, "数学学生", "ACTIVE", math.getId(), 18000);

        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/filter",
                Map.of("subjectId", chineseId(), "page", 1, "size", 20), SOURCE));

        assertEquals(1, data.path("total").asInt());
        assertEquals(1, data.path("list").size());
        assertEquals(chineseStudent.getId().longValue(), data.path("list").get(0).path("id").asLong());
        assertTrue(data.path("list").get(0).path("prices").toString().contains("语文"));
        assertTrue(!data.path("list").get(0).path("prices").toString().contains("数学"));

        JsonNode page2 = dataOf(postJson(TEACHER_A, "/api/students/filter",
                Map.of("subjectId", math.getId(), "page", 1, "size", 1), SOURCE));
        assertEquals(mathStudent.getId().longValue(), page2.path("list").get(0).path("id").asLong());
        assertEquals(1, page2.path("total").asInt());
    }

    @Test
    void keepsGradeStatusAndKeywordCombined() throws Exception {
        Subject math = seedSubject("数学", true, 2);
        createStudentWithCourse(TEACHER_A, "筛选学生", "ACTIVE", math.getId(), 18000);
        createStudentWithCourse(TEACHER_B, "其他老师学生", "ACTIVE", math.getId(), 18000);

        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/filter",
                Map.of("subjectId", math.getId(), "status", "ACTIVE", "keyword", "筛选", "page", 1, "size", 20), SOURCE));

        assertEquals(1, data.path("total").asInt());
        assertEquals("筛选学生", data.path("list").get(0).path("name").asText());
    }
}
