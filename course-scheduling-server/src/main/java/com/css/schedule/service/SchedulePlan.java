package com.css.schedule.service;

import com.css.lesson.entity.Lesson;
import com.css.schedule.dto.ScheduleChangeRequest;
import com.css.schedule.vo.ScheduleConflictVO;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import lombok.Data;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 排课只读计划结果（{@link SchedulePlanner#plan}）。
 *
 * <p>既供助手预览/影响摘要使用，也供 {@code ScheduleService.save} 在持有教师锁后应用；
 * 计划器本身不写任何业务表、不写操作日志、不出账。</p>
 */
@Data
public class SchedulePlan {

    private Long teacherId;
    private Long subjectId;
    private String subjectName;
    private YearMonth month;
    private String monthText;

    private List<ScheduleChangeRequest> normalizedChanges = new ArrayList<>();
    private List<SchedulePlanItem> items = new ArrayList<>();
    private List<ScheduleConflictVO> conflicts = new ArrayList<>();
    private Set<Long> affectedStudentIds = new LinkedHashSet<>();
    private Set<String> affectedBillMonths = new LinkedHashSet<>();

    /** 保存前仍为 DEFERRED_PENDING 的记录（id ASC），用于顺延汇总。 */
    private List<Lesson> deferredBefore = new ArrayList<>();

    // ---- 保存阶段需要的只读快照 ----
    private Map<Long, Course> courseById = new LinkedHashMap<>();
    private Map<Long, Student> studentById = new LinkedHashMap<>();
    private Map<Long, String> studentNameById = new LinkedHashMap<>();
    private Map<Long, String> subjectNameById = new LinkedHashMap<>();
    private Map<Long, Slot> slotById = new LinkedHashMap<>();
    private Map<Long, Lesson> lessonById = new LinkedHashMap<>();
}
