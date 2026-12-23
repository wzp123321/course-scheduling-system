package com.css.schedule.service;

import com.css.lesson.entity.Lesson;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import lombok.Data;

import java.time.LocalDate;

/**
 * 排课计划中的单条变更（请求顺序）。计划阶段全部为只读计算，保存阶段仅对 executable 项执行原写步骤。
 */
@Data
public class SchedulePlanItem {

    private String clientId;
    private String type;
    private String typeLabel;

    /** 是否可执行（保存时会调用原业务写/状态步骤）。 */
    private boolean executable;
    private String reason;
    private String reasonLabel;
    private ConflictOccupantVO occupant;

    private Long lessonId;
    private Long originLessonId;
    private Long studentId;
    private String studentName;
    private LocalDate date;
    private Long slotId;
    private String slotName;
    private LocalDate fromDate;
    private Long fromSlotId;
    private String fromSlotName;
    private String description;

    // ---- 保存阶段需要的只读快照（不参与预览序列化） ----
    private Lesson lesson;
    private Lesson origin;
    private Course newCourse;
    private Slot targetSlot;
    private LocalDate targetDate;
    private boolean studentChanged;
}
