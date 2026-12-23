package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.action.payload.BillMarkPaidPayload;
import com.css.agent.action.payload.LessonCompletePayload;
import com.css.agent.action.payload.LessonCorrectPayload;
import com.css.agent.action.payload.LessonLeavePayload;
import com.css.agent.action.payload.LessonNotePayload;
import com.css.agent.action.payload.LessonPartialPayload;
import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.action.payload.StudentUpdatePayload;
import com.css.agent.entity.AgentAction;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.mapper.StudentMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.TreeSet;

/**
 * 取得教师锁+动作行锁后、重算影响摘要前，锁定本次预览/摘要会读取的共享学生行。
 *
 * <p>学生可同时属于多位教师；教师锁只串行化同一位教师的写入，不能阻止另一位教师修改同一学生。
 * 所有学生行按 ID 升序、去重后在同一事务内 SELECT ... FOR UPDATE，保证与本事务后续
 * StudentService.lockOwnedForUpdate 的可重入锁顺序一致，也避免两位教师的多行加锁互相成环。
 * 这里只锁行，不替代摘要有变化时的 STALE 判定，也不改变既有条件终态更新。</p>
 */
@Component
public class AgentActionSharedRowLockService {

    private final StudentMapper studentMapper;
    private final LessonMapper lessonMapper;
    private final BillMapper billMapper;
    private final AgentActionSharedTargetResolver targetResolver;

    public AgentActionSharedRowLockService(StudentMapper studentMapper, LessonMapper lessonMapper,
                                           BillMapper billMapper,
                                           AgentActionSharedTargetResolver targetResolver) {
        this.studentMapper = studentMapper;
        this.lessonMapper = lessonMapper;
        this.billMapper = billMapper;
        this.targetResolver = targetResolver;
    }

    /** payload 为已按动作定义类型解析的对象；无共享学生依赖的动作不解锁任何行。 */
    public void lockSharedStudentRows(AgentAction action, Object payload) {
        TreeSet<Long> studentIds = new TreeSet<>();
        if (payload instanceof StudentUpdatePayload p) {
            add(studentIds, p.studentId());
        } else if (payload instanceof ScheduleSavePayload p) {
            studentIds.addAll(targetResolver.resolveScheduleStudentIds(action, p));
        } else if (payload instanceof LessonCompletePayload p) {
            addLessonStudent(studentIds, p.lessonId());
        } else if (payload instanceof LessonPartialPayload p) {
            addLessonStudent(studentIds, p.lessonId());
        } else if (payload instanceof LessonLeavePayload p) {
            addLessonStudent(studentIds, p.lessonId());
        } else if (payload instanceof LessonCorrectPayload p) {
            addLessonStudent(studentIds, p.lessonId());
        } else if (payload instanceof LessonNotePayload p) {
            addLessonStudent(studentIds, p.lessonId());
        } else if (payload instanceof BillMarkPaidPayload p) {
            if (p.billId() != null) {
                // 主键等值 FOR UPDATE：当前读，不建立 RR 快照，只锁账单记录本身。
                List<Bill> bills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                        .eq(Bill::getId, p.billId()).last("FOR UPDATE"));
                if (bills != null && !bills.isEmpty()) {
                    add(studentIds, bills.get(0).getStudentId());
                }
            }
        }
        // TreeSet 已去重升序；逐行 FOR UPDATE 持有到事务结束。
        for (Long studentId : studentIds) {
            studentMapper.selectForUpdate(studentId);
        }
    }

    private void addLessonStudent(TreeSet<Long> studentIds, Long lessonId) {
        if (lessonId == null) {
            return;
        }
        // 主键等值 FOR UPDATE：当前读，不建立 RR 快照，只锁课次记录本身。
        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getId, lessonId).last("FOR UPDATE"));
        if (lessons != null && !lessons.isEmpty()) {
            add(studentIds, lessons.get(0).getStudentId());
        }
    }

    private static void add(TreeSet<Long> studentIds, Long studentId) {
        if (studentId != null) {
            studentIds.add(studentId);
        }
    }
}
