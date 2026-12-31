-- ============================================================================
-- 独立教师课程管理系统 · MySQL 5.7/8.0 初始化建表脚本（共 16 张表）
-- 落地路径：course-scheduling-server/src/main/resources/db/migration/V1__init_schema.sql
--
-- 全局约定：
--   1. 引擎 InnoDB，字符集 utf8mb4，排序规则 utf8mb4_unicode_ci。
--   2. 金额字段一律 INT，单位「分」；时长字段一律 INT，单位「分钟」（D4）。
--   3. 状态/枚举字段 VARCHAR(32) 存枚举 code，枚举单源在后端
--      com.css.common.enums，并经 POST /api/meta/enums 下发。
--   4. 日期 DATE；一天内时刻 TIME；时间戳 DATETIME（东八区 Asia/Shanghai）。
--   5. 不建物理外键，关联完整性由应用层 + 事务保证；索引按 D13 建立。
--   6. 主键统一 BIGINT AUTO_INCREMENT；created_at / updated_at 由数据库默认值维护。
--   7. 学生不做物理删除；操作记录只追加（无 deleted 标记）。
--
-- 枚举 code 速查（完整标签见 api-contract.md / backend-design.md）：
--   lesson.status            : PENDING / COMPLETED / PARTIAL / DEFERRED_PENDING /
--                              DEFERRED_SCHEDULED / RESCHEDULED / LEAVE / CANCELLED
--   lesson.origin_type       : NEW / RESCHEDULE / DEFER / MAKEUP
--   lesson.deduction_state   : NULL / PENDING / BILLED / UNBILLED_REFUND
--   student.status           : ACTIVE / PAUSED / CLOSED / WITHDRAWN
--   course.status            : ACTIVE / CLOSED
--   bill.status              : UNPAID / PAID / CANCELLED
--   bill_item.item_type      : NORMAL / PRIOR_MONTH
--   refund.status            : PENDING_REFUND / REFUNDED
--   refund_pending.status    : PENDING / PROCESSED
--   operation_log.object_type: LESSON / BILL / REFUND / REFUND_PENDING / STUDENT
--   operation_log.source_client: web-admin / web-workbench / miniapp / system
-- ============================================================================


-- ----------------------------------------------------------------------------
-- 1. teacher 教师账号与画像
-- ----------------------------------------------------------------------------
CREATE TABLE `teacher` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone`             VARCHAR(20)  NOT NULL COMMENT '手机号（主账号，全局唯一）',
  `openid`            VARCHAR(64)  NULL DEFAULT NULL COMMENT '微信小程序 openid（附属标识，可空唯一）',
  `password_hash`     VARCHAR(100) NOT NULL COMMENT '密码加盐哈希（BCrypt）',
  `name`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '姓名/称呼（画像字段）',
  `city`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '所在城市（画像字段，仅展示）',
  `profile_completed` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '画像是否已完善：0 否（首次登录引导填写），1 是',
  `last_login_at`     DATETIME     NULL DEFAULT NULL COMMENT '最近登录时间',
  `admin_checklist_dismissed_at` DATETIME NULL DEFAULT NULL COMMENT '管理端新手清单「不再显示」时间；NULL 未关闭',
  `workbench_guide_seen_at`      DATETIME NULL DEFAULT NULL COMMENT '工作台首次指引已读时间；NULL 未读',
  `miniapp_guide_seen_at`        DATETIME NULL DEFAULT NULL COMMENT '小程序首次导览已读时间；NULL 未读',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_teacher_phone` (`phone`),
  UNIQUE KEY `uk_teacher_openid` (`openid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教师账号与画像（不提供注销/删除）';


-- ----------------------------------------------------------------------------
-- 2. subject 学科字典（第一版只读展示；V2 种子写入「语文」）
-- ----------------------------------------------------------------------------
CREATE TABLE `subject` (
  `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`       VARCHAR(32) NOT NULL COMMENT '学科名称（如 语文）',
  `enabled`    TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '启用状态：1 启用，0 停用（停用仅影响排课选择器）',
  `sort_order` INT         NOT NULL DEFAULT 0 COMMENT '排序值（升序）',
  `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_subject_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学科字典（第一版无增删改接口）';


-- ----------------------------------------------------------------------------
-- 3. student 学生档案（无 teacher_id：归属通过 course 反查，数据隔离根为 course）
-- ----------------------------------------------------------------------------
CREATE TABLE `student` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`         VARCHAR(32)  NOT NULL COMMENT '学生姓名',
  `gender`       VARCHAR(16)  NOT NULL DEFAULT '' COMMENT '性别 code：MALE / FEMALE / UNKNOWN / 空串（未填）',
  `grade`        VARCHAR(16)  NOT NULL COMMENT '年级（如 高一）',
  `address`      VARCHAR(126) NOT NULL DEFAULT '' COMMENT '家庭住址',
  `parent_name`  VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '家长联系人（选填）',
  `parent_phone` VARCHAR(20)  NOT NULL DEFAULT '' COMMENT '家长电话（选填）',
  `school`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '就读学校（选填）',
  `remark`       VARCHAR(255) NOT NULL DEFAULT '' COMMENT '备注（选填）',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE' COMMENT '在读状态 code：ACTIVE 在读 / PAUSED 暂停 / CLOSED 结课 / WITHDRAWN 退课',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_student_name` (`name`),
  KEY `idx_student_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生档案（纯档案，不做物理删除；不存 teacher_id 与课时余额）';


-- ----------------------------------------------------------------------------
-- 4. student_price 学生分学科收费标准（一名学生每学科一条，改价只影响之后新生成的收费单）
-- ----------------------------------------------------------------------------
CREATE TABLE `student_price` (
  `id`         BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `student_id` BIGINT NOT NULL COMMENT '学生 ID → student.id',
  `subject_id` BIGINT NOT NULL COMMENT '学科 ID → subject.id',
  `unit_price` INT    NOT NULL COMMENT '单价（分/节）',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_price` (`student_id`, `subject_id`),
  KEY `idx_student_price_subject` (`subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生分学科收费标准（单价快照在 bill_item，不在此表）';


-- ----------------------------------------------------------------------------
-- 5. course 课程（随「学生 + 学科」建档自动生成；仅随学生状态联动改写，无独立接口）
-- ----------------------------------------------------------------------------
CREATE TABLE `course` (
  `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id` BIGINT      NOT NULL COMMENT '教师 ID → teacher.id（数据隔离根）',
  `student_id` BIGINT      NOT NULL COMMENT '学生 ID → student.id',
  `subject_id` BIGINT      NOT NULL COMMENT '学科 ID → subject.id',
  `status`     VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '课程状态 code：ACTIVE 在读 / CLOSED 结课',
  `round`      INT         NOT NULL DEFAULT 1 COMMENT '课程轮次：建档为 1，每次复课 +1',
  `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_student_subject_round` (`student_id`, `subject_id`, `round`),
  KEY `idx_course_teacher_student` (`teacher_id`, `student_id`),
  KEY `idx_course_teacher_subject_status` (`teacher_id`, `subject_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程：承载 teacher+student+subject 归属，带状态与轮次，只由 StudentStateService 改写';


-- ----------------------------------------------------------------------------
-- 6. slot 时段模板（无启用/停用；计划时长由起止时间推导；改模板不动历史课次快照）
-- ----------------------------------------------------------------------------
CREATE TABLE `slot` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`  BIGINT      NOT NULL COMMENT '教师 ID → teacher.id',
  `name`        VARCHAR(20) NOT NULL COMMENT '时段名称（如 上午）',
  `start_time`  TIME        NOT NULL COMMENT '开始时间（HH:mm）',
  `end_time`    TIME        NOT NULL COMMENT '结束时间（HH:mm，必须大于开始时间）',
  `sort_order`  INT         NOT NULL DEFAULT 0 COMMENT '排序值（升序，决定排课网格列顺序）',
  `created_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_slot_teacher_sort` (`teacher_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教师时段模板（可删改；不设停用；删除不影响已生成课次的时段快照）';


-- ----------------------------------------------------------------------------
-- 7. lesson 课次（单表承载全部状态与派生关系，D2）
--    - 活记录：PENDING / COMPLETED / PARTIAL / DEFERRED_PENDING
--    - 死记录（留痕）：DEFERRED_SCHEDULED / RESCHEDULED / LEAVE / CANCELLED
--    - DEFERRED_PENDING 无日期（lesson_date = NULL）；其余状态有日期
--    - 暂停待排 = status=PENDING 且 paused_pending=1（不改状态）
--    - belong_month：归属月份，用于看板按月统计与计费归属
--      · 有日期课次 = lesson_date 所在月
--      · DEFERRED_PENDING = 来源课次（请假/顺延/暂停恢复前）所在月
-- ----------------------------------------------------------------------------
CREATE TABLE `lesson` (
  `id`                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`        BIGINT      NOT NULL COMMENT '教师 ID → teacher.id',
  `student_id`        BIGINT      NOT NULL COMMENT '学生 ID → student.id（冗余，便于按学生查询与隔离）',
  `course_id`         BIGINT      NOT NULL COMMENT '课程 ID → course.id（学科通过 course.subject_id 带出，课次不冗余存学科）',
  `lesson_date`       DATE        NULL DEFAULT NULL COMMENT '上课日期；DEFERRED_PENDING（顺延待排）为 NULL',
  `slot_id`           BIGINT      NULL DEFAULT NULL COMMENT '生成时所选时段模板 ID（仅作排课网格列定位；模板删除后保留原值；展示/冲突基准见 backend-design）',
  `slot_name`         VARCHAR(20) NOT NULL COMMENT '时段快照-名称',
  `slot_start`        TIME        NOT NULL COMMENT '时段快照-开始时间（HH:mm）',
  `slot_end`          TIME        NOT NULL COMMENT '时段快照-结束时间（HH:mm）',
  `planned_minutes`   INT         NOT NULL COMMENT '时段快照-计划时长（分钟）= slot_end - slot_start',
  `actual_minutes`    INT         NULL DEFAULT NULL COMMENT '实上时长（分钟）：COMPLETED=planned_minutes；PARTIAL=教师填写；其余 NULL',
  `short_minutes`     INT         NOT NULL DEFAULT 0 COMMENT '少上时长（分钟）= planned_minutes - actual_minutes（仅 PARTIAL 有值，其余 0）',
  `status`            VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '课次状态 code：PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING/DEFERRED_SCHEDULED/RESCHEDULED/LEAVE/CANCELLED',
  `bill_id`           BIGINT      NULL DEFAULT NULL COMMENT '计费归属收费单 ID；NULL=未计费（已收账单后新加/待并入下一张账单的往月补计）',
  `origin_type`       VARCHAR(32) NOT NULL DEFAULT 'NEW' COMMENT '来源类型 code：NEW 新增排课 / RESCHEDULE 调课生成 / DEFER 请假或顺延生成待排 / MAKEUP 顺延补课生成',
  `origin_lesson_id`  BIGINT      NULL DEFAULT NULL COMMENT '来源课次 ID：调课原课次 / 顺延待排的原课次 / 顺延补课的原顺延待排记录',
  `paused_pending`    TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '暂停待排标记：1=学生暂停期间挂起（状态仍为 PENDING，计入未上）；恢复时清 0 并转 DEFERRED_PENDING',
  `deduction_state`   VARCHAR(32) NULL DEFAULT NULL COMMENT '少上折价状态 code：NULL 无折价 / PENDING 待入账 / BILLED 已入账账单 / UNBILLED_REFUND 已转未挂账退款',
  `deduction_amount`  INT         NOT NULL DEFAULT 0 COMMENT '少上折价金额（分）= round(short_minutes / planned_minutes × 单价快照)，仅 PARTIAL 有值',
  `belong_month`      CHAR(7)     NOT NULL COMMENT '归属月份 YYYY-MM（统计/计费归属）：有日期课次=lesson_date 所在月；DEFERRED_PENDING=来源课次所在月',
  `remark`            VARCHAR(255) NOT NULL DEFAULT '' COMMENT '留痕说明（如「调至 2027-01-06 19:00-20:30」「退课作废」「取消排课」）',
  `created_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_lesson_teacher_date` (`teacher_id`, `lesson_date`),
  KEY `idx_lesson_student_date` (`student_id`, `lesson_date`),
  KEY `idx_lesson_bill` (`bill_id`),
  KEY `idx_lesson_course` (`course_id`),
  KEY `idx_lesson_origin_lesson` (`origin_lesson_id`),
  KEY `idx_lesson_student_status` (`student_id`, `status`),
  KEY `idx_lesson_teacher_belong_status` (`teacher_id`, `belong_month`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课次：教学与账务唯一事实源，状态流转统一走 LessonStateService';


-- ----------------------------------------------------------------------------
-- 8. lesson_note 课后记录（每课次最多一条；内容/作业/反馈均可选填，章节写在内容里）
-- ----------------------------------------------------------------------------
CREATE TABLE `lesson_note` (
  `id`         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `lesson_id`  BIGINT        NOT NULL COMMENT '课次 ID → lesson.id',
  `content`    VARCHAR(500)  NOT NULL DEFAULT '' COMMENT '本节课内容（选填，章节写在这里）',
  `homework`   VARCHAR(200)  NOT NULL DEFAULT '' COMMENT '作业（选填）',
  `feedback`   VARCHAR(300)  NOT NULL DEFAULT '' COMMENT '简要反馈（选填）',
  `created_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_lesson_note_lesson` (`lesson_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课后记录（完成/部分上课时选填，支持后续补录；每课次唯一）';


-- ----------------------------------------------------------------------------
-- 9. bill 收费单（每生每月最多一张；保存排课触发 generateForMonth 生成/重算）
-- ----------------------------------------------------------------------------
CREATE TABLE `bill` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`   BIGINT       NOT NULL COMMENT '教师 ID → teacher.id',
  `student_id`   BIGINT       NOT NULL COMMENT '学生 ID → student.id',
  `month`        CHAR(7)      NOT NULL COMMENT '收费月份 YYYY-MM',
  `total_amount` INT          NOT NULL DEFAULT 0 COMMENT '总额（分）= Σ明细小计 − Σ少上折价扣减，防御性不小于 0',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'UNPAID' COMMENT '收费单状态 code：UNPAID 未收 / PAID 已收 / CANCELLED 已取消（退课且已上 0 节）',
  `paid_date`    DATE         NULL DEFAULT NULL COMMENT '收款日期（仅当前状态用；撤销时清空，历史在 operation_log）',
  `remark`       VARCHAR(500) NOT NULL DEFAULT '' COMMENT '最近一次标记已收/撤销时填写的备注（历史在 operation_log）',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bill_student_month` (`student_id`, `month`),
  KEY `idx_bill_teacher_month` (`teacher_id`, `month`),
  KEY `idx_bill_teacher_status_paid_date` (`teacher_id`, `status`, `paid_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单：每生每月一张，分学科明细 + 少上折价扣减';


-- ----------------------------------------------------------------------------
-- 10. bill_item 收费单明细行（分学科 + 正常/往月补计；单价快照在此表）
--     - NORMAL      ：source_month = bill.month，来源月内未计费课次
--     - PRIOR_MONTH ：source_month = 更早来源月份（往月已收账单后新加、未计费课次，按学科+来源月单独成行）
-- ----------------------------------------------------------------------------
CREATE TABLE `bill_item` (
  `id`           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bill_id`      BIGINT      NOT NULL COMMENT '收费单 ID → bill.id',
  `subject_id`   BIGINT      NOT NULL COMMENT '学科 ID → subject.id',
  `item_type`    VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '明细类型 code：NORMAL 正常计费 / PRIOR_MONTH 往月补计',
  `source_month` CHAR(7)     NOT NULL COMMENT '来源月份 YYYY-MM（NORMAL=bill.month；PRIOR_MONTH=课次原所属月）',
  `lesson_count` INT         NOT NULL COMMENT '计费课次数',
  `unit_price`   INT         NOT NULL COMMENT '单价快照（分/节，生成/首次并入时锁定，后续改价不影响）',
  `subtotal`     INT         NOT NULL COMMENT '小计（分）= lesson_count × unit_price',
  `created_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bill_item_line` (`bill_id`, `subject_id`, `item_type`, `source_month`),
  KEY `idx_bill_item_bill_subject` (`bill_id`, `subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单明细行（分学科；单价快照；含往月补计行）';


-- ----------------------------------------------------------------------------
-- 11. bill_deduction 少上折价扣减明细（每笔折价只入账一张收费单）
-- ----------------------------------------------------------------------------
CREATE TABLE `bill_deduction` (
  `id`               BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bill_id`          BIGINT   NOT NULL COMMENT '收费单 ID → bill.id',
  `lesson_id`        BIGINT   NOT NULL COMMENT '来源课次 ID → lesson.id（PARTIAL 折价课次）',
  `student_id`       BIGINT   NOT NULL COMMENT '学生 ID → student.id（冗余）',
  `subject_id`       BIGINT   NOT NULL COMMENT '学科 ID → subject.id（冗余，用于展示）',
  `source_month`     CHAR(7)  NOT NULL COMMENT '来源月份 YYYY-MM（折价课次所属月，即发生月份）',
  `short_minutes`    INT      NOT NULL COMMENT '少上时长（分钟）',
  `planned_minutes`  INT      NOT NULL COMMENT '计划时长（分钟）',
  `deduction_amount` INT      NOT NULL COMMENT '扣减金额（分，正数表示从总额中扣减）',
  `created_at`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bill_deduction_lesson` (`lesson_id`),
  KEY `idx_bill_deduction_bill` (`bill_id`),
  KEY `idx_bill_deduction_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单少上折价扣减明细（负向明细；每课次折价只入账一次）';


-- ----------------------------------------------------------------------------
-- 12. refund 退费单（退课整退结算按原收费单逐张生成；原收费单金额不改）
-- ----------------------------------------------------------------------------
CREATE TABLE `refund` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`   BIGINT       NOT NULL COMMENT '教师 ID → teacher.id',
  `student_id`   BIGINT       NOT NULL COMMENT '学生 ID → student.id',
  `bill_id`      BIGINT       NOT NULL COMMENT '原收费单 ID → bill.id',
  `total_amount` INT          NOT NULL DEFAULT 0 COMMENT '退费金额（分）= Σ各科未上节数 × 单价快照',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'PENDING_REFUND' COMMENT '退费单状态 code：PENDING_REFUND 待退 / REFUNDED 已退',
  `refund_date`  DATE         NULL DEFAULT NULL COMMENT '实际到账日期（标记已退时填写）',
  `remark`       VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注（生成时为系统摘要，标记已退时追加教师备注）',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_bill` (`bill_id`),
  KEY `idx_refund_teacher_status` (`teacher_id`, `status`),
  KEY `idx_refund_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退费单（退课结算生成；待退/已退两态）';


-- ----------------------------------------------------------------------------
-- 13. refund_item 退费单明细行（分学科：退课节数 = 未上节数，单价快照）
-- ----------------------------------------------------------------------------
CREATE TABLE `refund_item` (
  `id`           BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  `refund_id`    BIGINT   NOT NULL COMMENT '退费单 ID → refund.id',
  `subject_id`   BIGINT   NOT NULL COMMENT '学科 ID → subject.id',
  `lesson_count` INT      NOT NULL COMMENT '退课节数（该收费单该学科未上节数）',
  `unit_price`   INT      NOT NULL COMMENT '单价快照（分/节，取原收费单明细行）',
  `subtotal`     INT      NOT NULL COMMENT '小计（分）= lesson_count × unit_price',
  `created_at`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_refund_item_refund` (`refund_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退费单明细行（分学科；单价快照）';


-- ----------------------------------------------------------------------------
-- 14. refund_pending 未挂账退款（少上折价次月无收费单可挂时生成；待办跨月不消失）
-- ----------------------------------------------------------------------------
CREATE TABLE `refund_pending` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`       BIGINT       NOT NULL COMMENT '教师 ID → teacher.id',
  `student_id`       BIGINT       NOT NULL COMMENT '学生 ID → student.id',
  `source_lesson_id` BIGINT       NOT NULL COMMENT '来源课次 ID → lesson.id（产生折价的 PARTIAL 课次）',
  `source_month`     CHAR(7)      NOT NULL COMMENT '来源月份 YYYY-MM（折价发生月份，即待办展示的归属月份）',
  `amount`           INT          NOT NULL COMMENT '金额（分）= 该课次少上折价',
  `status`           VARCHAR(32)  NOT NULL DEFAULT 'PENDING' COMMENT '状态 code：PENDING 待处理 / PROCESSED 已处理（已转账）',
  `processed_at`     DATETIME     NULL DEFAULT NULL COMMENT '处理时间（标记已转账时写入）',
  `remark`           VARCHAR(500) NOT NULL DEFAULT '' COMMENT '处理备注（标记已转账时填写）',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_pending_lesson` (`source_lesson_id`),
  KEY `idx_refund_pending_teacher_status` (`teacher_id`, `status`),
  KEY `idx_refund_pending_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='未挂账退款（少上折价无处挂账；线下转账后标记已处理）';


-- ----------------------------------------------------------------------------
-- 15. operation_log 操作记录（统一留痕，只追加，不允许修改/删除）
-- ----------------------------------------------------------------------------
CREATE TABLE `operation_log` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`    BIGINT       NOT NULL COMMENT '教师 ID → teacher.id',
  `student_id`    BIGINT       NULL DEFAULT NULL COMMENT '所属学生 ID（按学生维度合并查询用；学生对象本身时=object_id）',
  `object_type`   VARCHAR(32)  NOT NULL COMMENT '对象类型 code：LESSON 课次 / BILL 收费单 / REFUND 退费单 / REFUND_PENDING 未挂账退款 / STUDENT 学生',
  `object_id`     BIGINT       NOT NULL COMMENT '对象 ID',
  `action`        VARCHAR(64)  NOT NULL COMMENT '动作 code（见 operationAction 枚举，如 LESSON_COMPLETE / BILL_MARK_PAID / STUDENT_WITHDRAW）',
  `from_status`   VARCHAR(32)  NULL DEFAULT NULL COMMENT '原状态 code（新增类动作为 NULL；暂停待排为 PENDING→PENDING）',
  `to_status`     VARCHAR(32)  NULL DEFAULT NULL COMMENT '新状态 code（新增类动作为目标状态；随动作对应对象的枚举）',
  `remark`        VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注（选填）',
  `extra`         VARCHAR(500) NULL DEFAULT NULL COMMENT '扩展信息 JSON 字符串（如撤销收款时记录原收款日期 {"originalPaidDate":"2026-12-28"}、部分上课记录时长与折价）',
  `actor_id`      BIGINT       NOT NULL COMMENT '操作人教师 ID（系统任务写入时为该数据所属教师 ID）',
  `source_client` VARCHAR(32)  NOT NULL COMMENT '来源端 code：web-admin / web-workbench / miniapp / system（仅系统定时任务使用）',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间（东八区）',
  PRIMARY KEY (`id`),
  KEY `idx_oplog_object` (`object_type`, `object_id`),
  KEY `idx_oplog_student_time` (`student_id`, `created_at`),
  KEY `idx_oplog_teacher_time` (`teacher_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='操作记录（统一留痕：对象/动作/原状态→新状态/备注/操作人/来源端/时间）';


-- ----------------------------------------------------------------------------
-- 16. attachment 附件（操作记录图片；先上传落盘得到 id+url，写操作记录时绑定 log_id）
-- ----------------------------------------------------------------------------
CREATE TABLE `attachment` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`    BIGINT       NOT NULL COMMENT '上传教师 ID → teacher.id',
  `log_id`        BIGINT       NULL DEFAULT NULL COMMENT '关联操作记录 ID → operation_log.id；上传后尚未绑定操作记录时为 NULL',
  `url`           VARCHAR(255) NOT NULL COMMENT '相对访问 URL（如 /uploads/2026/12/{uuid}.png），静态映射 /uploads/** 对外提供',
  `original_name` VARCHAR(255) NOT NULL DEFAULT '' COMMENT '原始文件名',
  `content_type`  VARCHAR(100) NOT NULL DEFAULT '' COMMENT 'MIME 类型',
  `size_bytes`    BIGINT       NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  PRIMARY KEY (`id`),
  KEY `idx_attachment_log` (`log_id`),
  KEY `idx_attachment_teacher` (`teacher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='附件（操作记录图片，落本机磁盘，第一版不做对象存储）';


-- ============================================================================
-- V2__seed_subject.sql（独立迁移文件，内容如下；本文件仅以注释给出片段，不随 V1 执行）
-- ----------------------------------------------------------------------------
-- INSERT INTO `subject` (`name`, `enabled`, `sort_order`) VALUES ('语文', 1, 1);
-- ============================================================================
