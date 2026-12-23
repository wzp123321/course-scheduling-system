package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.entity.AgentAction;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.entity.Course;
import com.css.student.mapper.CourseMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.TreeSet;

/**
 * 只读解析排课预览/摘要依赖的共享学生 ID。
 *
 * <p>必须用独立短事务读取：确认执行事务是 MySQL 默认 REPEATABLE-READ，若在主事务里先做普通 SELECT
 * 解析范围，会过早建立一致性读快照；即使随后取得学生行锁并等到另一教师提交，重算仍可能读到旧快照。
 * 本方法在 REQUIRES_NEW + READ_COMMITTED 中只读取候选 ID 并立即提交，不触碰主事务快照，也不持有行锁。
 * 持有教师锁保证本教师课程/课次范围稳定；真正的共享学生行锁由调用方在重算前按升序取得。
 * 课次/账单等按主键的候选行由调用方在主事务中用锁定读取得（不建立一致性快照、仅锁记录本身），
 * 因此只有需要按教师扫描全部课程的排课动作才使用本短事务，避免普通确认多占一个连接。</p>
 */
@Service
public class AgentActionSharedTargetResolver {

    private final CourseMapper courseMapper;
    private final LessonMapper lessonMapper;

    public AgentActionSharedTargetResolver(CourseMapper courseMapper, LessonMapper lessonMapper) {
        this.courseMapper = courseMapper;
        this.lessonMapper = lessonMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true, isolation = Isolation.READ_COMMITTED)
    public TreeSet<Long> resolveScheduleStudentIds(AgentAction action, ScheduleSavePayload p) {
        TreeSet<Long> studentIds = new TreeSet<>();
        // SchedulePlanner.preview 会读取该教师全部课程对应的学生（状态/姓名/收费）以及变更中显式 studentId。
        List<Course> courses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, action.getTeacherId()));
        if (courses != null) {
            for (Course course : courses) {
                if (course != null) {
                    add(studentIds, course.getStudentId());
                }
            }
        }
        if (p != null && p.changes() != null) {
            for (ScheduleSavePayload.Change change : p.changes()) {
                if (change == null) {
                    continue;
                }
                add(studentIds, change.studentId());
                addLessonStudent(studentIds, change.lessonId());
                addLessonStudent(studentIds, change.originLessonId());
            }
        }
        return studentIds;
    }

    private void addLessonStudent(TreeSet<Long> studentIds, Long lessonId) {
        if (lessonId == null) {
            return;
        }
        Lesson lesson = lessonMapper.selectById(lessonId);
        if (lesson != null) {
            add(studentIds, lesson.getStudentId());
        }
    }

    private static void add(TreeSet<Long> studentIds, Long studentId) {
        if (studentId != null) {
            studentIds.add(studentId);
        }
    }
}
