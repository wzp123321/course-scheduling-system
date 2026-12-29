package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.log.entity.OperationLog;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 既有学生新增学科：新增收费标准与一轮在读课程，并校验归属、状态与重复。
 */
@Transactional
class StudentSubjectAddApiTest extends StudentStateTestSupport {

    @Test
    void addSubjectCreatesPriceCourseAndWritesLog() throws Exception {
        Subject math = seedSubject("数学", true, 2);
        Student student = createStudentWithCourse(TEACHER_A, "新增学科学生", "ACTIVE", chineseId(), 20000);

        JsonNode data = dataOf(postJson(TEACHER_A, "/api/students/" + student.getId() + "/subjects",
                Map.of("subjectId", math.getId(), "unitPrice", 18000), SOURCE));

        assertTrue(data.path("prices").toString().contains("数学"));
        assertEquals(2, studentPriceMapper.selectCount(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, student.getId())));
        Course mathCourse = courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getStudentId, student.getId())
                .eq(Course::getSubjectId, math.getId()));
        assertEquals("ACTIVE", mathCourse.getStatus());
        assertEquals(1, mathCourse.getRound());
        assertEquals(2, data.path("courses").size());

        OperationLog log = singleStudentLog(student.getId(), "STUDENT_PRICE_UPDATE");
        assertTrue(log.getRemark().contains("新增学科"));
        assertTrue(log.getExtra().contains("\"newSubject\":true"));
        assertTrue(log.getExtra().contains("\"subjectId\":" + math.getId()));
    }

    @Test
    void pausedStudentCanAddSubject() throws Exception {
        Subject math = seedSubject("数学", true, 2);
        Student student = createStudentWithCourse(TEACHER_A, "暂停新增学科", "PAUSED", chineseId(), 20000);

        dataOf(postJson(TEACHER_A, "/api/students/" + student.getId() + "/subjects",
                Map.of("subjectId", math.getId(), "unitPrice", 18000), SOURCE));

        assertEquals(2, studentPriceMapper.selectCount(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, student.getId())));
    }

    @Test
    void rejectsDuplicateSubjectOtherTeacherAndInvalidStatus() throws Exception {
        Subject math = seedSubject("数学", true, 2);
        Student active = createStudentWithCourse(TEACHER_A, "重复学科", "ACTIVE", chineseId(), 20000);

        assertCode(40902, postJson(TEACHER_A, "/api/students/" + active.getId() + "/subjects",
                Map.of("subjectId", chineseId(), "unitPrice", 21000), SOURCE));
        assertEquals(1, studentPriceMapper.selectCount(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, active.getId())));

        assertCode(40401, postJson(TEACHER_B, "/api/students/" + active.getId() + "/subjects",
                Map.of("subjectId", math.getId(), "unitPrice", 18000), SOURCE));

        Student withdrawn = createStudentWithCourse(TEACHER_A, "退课新增学科", "WITHDRAWN", math.getId(), 18000);
        assertCode(42206, postJson(TEACHER_A, "/api/students/" + withdrawn.getId() + "/subjects",
                Map.of("subjectId", chineseId(), "unitPrice", 20000), SOURCE));
    }
}
