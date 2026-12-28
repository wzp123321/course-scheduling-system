-- ============================================================================
-- 账务模块 · v1.0
-- ============================================================================

-- 收费单：每生每月一张，分学科明细 + 少上折价扣减
CREATE TABLE `css_bill` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`   BIGINT       NOT NULL COMMENT '教师 ID → css_teacher.id',
  `student_id`   BIGINT       NOT NULL COMMENT '学生 ID → css_student.id',
  `month`        CHAR(7)      NOT NULL COMMENT '收费月份 YYYY-MM',
  `total_amount` INT          NOT NULL DEFAULT 0 COMMENT '总额（分）= Σ明细小计 − Σ少上折价扣减，防御性不小于 0',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'UNPAID' COMMENT '收费单状态 code：UNPAID 未收 / PAID 已收 / CANCELLED 已取消（退课且已上 0 节）',
  `paid_date`    DATE         NULL DEFAULT NULL COMMENT '收款日期（仅当前状态用；撤销时清空，历史在 css_operation_log）',
  `remark`       VARCHAR(500) NOT NULL DEFAULT '' COMMENT '最近一次标记已收/撤销时填写的备注（历史在 css_operation_log）',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_bill_student_month` (`student_id`, `month`),
  KEY `idx_css_bill_teacher_month` (`teacher_id`, `month`),
  KEY `idx_css_bill_teacher_status_paid_date` (`teacher_id`, `status`, `paid_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单';

-- 收费单明细行（分学科 + 正常/往月补计；单价快照在此表）
CREATE TABLE `css_bill_item` (
  `id`           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bill_id`      BIGINT      NOT NULL COMMENT '收费单 ID → css_bill.id',
  `subject_id`   BIGINT      NOT NULL COMMENT '学科 ID → css_subject.id',
  `item_type`    VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '明细类型 code：NORMAL 正常计费 / PRIOR_MONTH 往月补计',
  `source_month` CHAR(7)     NOT NULL COMMENT '来源月份 YYYY-MM（NORMAL=bill.month；PRIOR_MONTH=课次原所属月）',
  `lesson_count` INT         NOT NULL COMMENT '计费课次数',
  `unit_price`   INT         NOT NULL COMMENT '单价快照（分/节，生成/首次并入时锁定，后续改价不影响）',
  `subtotal`     INT         NOT NULL COMMENT '小计（分）= lesson_count × unit_price',
  `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_bill_item_line` (`bill_id`, `subject_id`, `item_type`, `source_month`),
  KEY `idx_css_bill_item_bill_subject` (`bill_id`, `subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单明细行';

-- 收费单少上折价扣减明细（负向明细；每课次折价只入账一次）
CREATE TABLE `css_bill_deduction` (
  `id`               BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bill_id`          BIGINT   NOT NULL COMMENT '收费单 ID → css_bill.id',
  `lesson_id`        BIGINT   NOT NULL COMMENT '来源课次 ID → css_lesson.id（PARTIAL 折价课次）',
  `student_id`       BIGINT   NOT NULL COMMENT '学生 ID → css_student.id（冗余）',
  `subject_id`       BIGINT   NOT NULL COMMENT '学科 ID → css_subject.id（冗余，用于展示）',
  `source_month`     CHAR(7)  NOT NULL COMMENT '来源月份 YYYY-MM（折价课次所属月，即发生月份）',
  `short_minutes`    INT      NOT NULL COMMENT '少上时长（分钟）',
  `planned_minutes`  INT      NOT NULL COMMENT '计划时长（分钟）',
  `deduction_amount` INT      NOT NULL COMMENT '扣减金额（分，正数表示从总额中扣减）',
  `create_time`      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_bill_deduction_lesson` (`lesson_id`),
  KEY `idx_css_bill_deduction_bill` (`bill_id`),
  KEY `idx_css_bill_deduction_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收费单少上折价扣减明细';

-- 退费单（退课结算生成；待退/已退两态）
CREATE TABLE `css_refund` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`   BIGINT       NOT NULL COMMENT '教师 ID → css_teacher.id',
  `student_id`   BIGINT       NOT NULL COMMENT '学生 ID → css_student.id',
  `bill_id`      BIGINT       NOT NULL COMMENT '原收费单 ID → css_bill.id',
  `total_amount` INT          NOT NULL DEFAULT 0 COMMENT '退费金额（分）= Σ各科未上节数 × 单价快照',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'PENDING_REFUND' COMMENT '退费单状态 code：PENDING_REFUND 待退 / REFUNDED 已退',
  `refund_date`  DATE         NULL DEFAULT NULL COMMENT '实际到账日期（标记已退时填写）',
  `remark`       VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注（生成时为系统摘要，标记已退时追加教师备注）',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_refund_bill` (`bill_id`),
  KEY `idx_css_refund_teacher_status` (`teacher_id`, `status`),
  KEY `idx_css_refund_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退费单';

-- 退费单明细行（分学科；单价快照）
CREATE TABLE `css_refund_item` (
  `id`           BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  `refund_id`    BIGINT   NOT NULL COMMENT '退费单 ID → css_refund.id',
  `subject_id`   BIGINT   NOT NULL COMMENT '学科 ID → css_subject.id',
  `lesson_count` INT      NOT NULL COMMENT '退课节数（该收费单该学科未上节数）',
  `unit_price`   INT      NOT NULL COMMENT '单价快照（分/节，取原收费单明细行）',
  `subtotal`     INT      NOT NULL COMMENT '小计（分）= lesson_count × unit_price',
  `create_time`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_refund_item_refund` (`refund_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退费单明细行';

-- 未挂账退款（少上折价无处挂账；线下转账后标记已处理）
CREATE TABLE `css_refund_pending` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`       BIGINT       NOT NULL COMMENT '教师 ID → css_teacher.id',
  `student_id`       BIGINT       NOT NULL COMMENT '学生 ID → css_student.id',
  `source_lesson_id` BIGINT       NOT NULL COMMENT '来源课次 ID → css_lesson.id（产生折价的 PARTIAL 课次）',
  `source_month`     CHAR(7)      NOT NULL COMMENT '来源月份 YYYY-MM（折价发生月份，即待办展示的归属月份）',
  `amount`           INT          NOT NULL COMMENT '金额（分）= 该课次少上折价',
  `status`           VARCHAR(32)  NOT NULL DEFAULT 'PENDING' COMMENT '状态 code：PENDING 待处理 / PROCESSED 已处理（已转账）',
  `processed_at`     DATETIME     NULL DEFAULT NULL COMMENT '处理时间（标记已转账时写入）',
  `remark`           VARCHAR(500) NOT NULL DEFAULT '' COMMENT '处理备注（标记已转账时填写）',
  `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_refund_pending_lesson` (`source_lesson_id`),
  KEY `idx_css_refund_pending_teacher_status` (`teacher_id`, `status`),
  KEY `idx_css_refund_pending_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='未挂账退款';
