-- ============================================================================
-- 课次模块 · v1.0
-- ============================================================================

-- 课次：教学与账务唯一事实源，状态流转统一走 LessonStateService
CREATE TABLE `css_lesson` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`        BIGINT       NOT NULL COMMENT '教师 ID → css_teacher.id',
  `student_id`        BIGINT       NOT NULL COMMENT '学生 ID → css_student.id（冗余，便于按学生查询与隔离）',
  `course_id`         BIGINT       NOT NULL COMMENT '课程 ID → css_course.id（学科通过 course.subject_id 带出，课次不冗余存学科）',
  `lesson_date`       DATE         NULL DEFAULT NULL COMMENT '上课日期；DEFERRED_PENDING（顺延待排）为 NULL',
  `slot_id`           BIGINT       NULL DEFAULT NULL COMMENT '生成时所选时段模板 ID（仅作排课网格列定位；模板删除后保留原值）',
  `slot_name`         VARCHAR(20)  NOT NULL COMMENT '时段快照-名称',
  `slot_start`        TIME         NOT NULL COMMENT '时段快照-开始时间（HH:mm）',
  `slot_end`          TIME         NOT NULL COMMENT '时段快照-结束时间（HH:mm）',
  `planned_minutes`   INT          NOT NULL COMMENT '时段快照-计划时长（分钟）= slot_end - slot_start',
  `actual_minutes`    INT          NULL DEFAULT NULL COMMENT '实上时长（分钟）：COMPLETED=planned_minutes；PARTIAL=教师填写；其余 NULL',
  `short_minutes`     INT          NOT NULL DEFAULT 0 COMMENT '少上时长（分钟）= planned_minutes - actual_minutes（仅 PARTIAL 有值，其余 0）',
  `status`            VARCHAR(32)  NOT NULL DEFAULT 'PENDING' COMMENT '课次状态 code：PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING/DEFERRED_SCHEDULED/RESCHEDULED/LEAVE/CANCELLED',
  `bill_id`           BIGINT       NULL DEFAULT NULL COMMENT '计费归属收费单 ID；NULL=未计费',
  `origin_type`       VARCHAR(32)  NOT NULL DEFAULT 'NEW' COMMENT '来源类型 code：NEW 新增排课 / RESCHEDULE 调课生成 / DEFER 请假或顺延生成待排 / MAKEUP 顺延补课生成',
  `origin_lesson_id`  BIGINT       NULL DEFAULT NULL COMMENT '来源课次 ID：调课原课次 / 顺延待排的原课次 / 顺延补课的原顺延待排记录',
  `deferred_from_date` DATE        NULL DEFAULT NULL COMMENT '顺延原日期（留痕/补课保留，暂停恢复时在清空 lesson_date 前复制）',
  `paused_pending`    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '暂停待排标记：1=学生暂停期间挂起（状态仍为 PENDING，计入未上）；恢复时清 0 并转 DEFERRED_PENDING',
  `deduction_state`   VARCHAR(32)  NULL DEFAULT NULL COMMENT '少上折价状态 code：NULL 无折价 / PENDING 待入账 / BILLED 已入账账单 / UNBILLED_REFUND 已转未挂账退款',
  `deduction_amount`  INT          NOT NULL DEFAULT 0 COMMENT '少上折价金额（分）= round(short_minutes / planned_minutes × 单价快照)，仅 PARTIAL 有值',
  `belong_month`      CHAR(7)      NOT NULL COMMENT '归属月份 YYYY-MM（统计/计费归属）：有日期课次=lesson_date 所在月；DEFERRED_PENDING=来源课次所在月',
  `remark`            VARCHAR(255) NOT NULL DEFAULT '' COMMENT '留痕说明（如「调至 2027-01-06 19:00-20:30」「退课作废」「取消排课」）',
  `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_lesson_teacher_date` (`teacher_id`, `lesson_date`),
  KEY `idx_css_lesson_student_date` (`student_id`, `lesson_date`),
  KEY `idx_css_lesson_bill` (`bill_id`),
  KEY `idx_css_lesson_course` (`course_id`),
  KEY `idx_css_lesson_origin_lesson` (`origin_lesson_id`),
  KEY `idx_css_lesson_origin_type` (`origin_type`, `origin_lesson_id`),
  KEY `idx_css_lesson_student_status` (`student_id`, `status`),
  KEY `idx_css_lesson_teacher_belong_status` (`teacher_id`, `belong_month`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课次';

-- 课后记录（每课次最多一条；内容/作业/反馈均可选填，章节写在内容里）
CREATE TABLE `css_lesson_note` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `lesson_id`   BIGINT       NOT NULL COMMENT '课次 ID → css_lesson.id',
  `content`     VARCHAR(500) NOT NULL DEFAULT '' COMMENT '本节课内容（选填，章节写在这里）',
  `homework`    VARCHAR(200) NOT NULL DEFAULT '' COMMENT '作业（选填）',
  `feedback`    VARCHAR(300) NOT NULL DEFAULT '' COMMENT '简要反馈（选填）',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_lesson_note_lesson` (`lesson_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课后记录';
