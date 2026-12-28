-- ============================================================================
-- 操作记录与附件模块 · v1.0
-- ============================================================================

-- 操作记录（统一留痕，只追加，不允许修改/删除）
CREATE TABLE `css_operation_log` (
  `id`                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`           BIGINT       NOT NULL COMMENT '教师 ID → css_teacher.id',
  `student_id`           BIGINT       NULL DEFAULT NULL COMMENT '所属学生 ID（按学生维度合并查询用；学生对象本身时=object_id）',
  `object_type`          VARCHAR(32)  NOT NULL COMMENT '对象类型 code：LESSON 课次 / BILL 收费单 / REFUND 退费单 / REFUND_PENDING 未挂账退款 / STUDENT 学生',
  `object_id`            BIGINT       NOT NULL COMMENT '对象 ID',
  `action`               VARCHAR(64)  NOT NULL COMMENT '动作 code（如 LESSON_COMPLETE / BILL_MARK_PAID / STUDENT_WITHDRAW）',
  `from_status`          VARCHAR(32)  NULL DEFAULT NULL COMMENT '原状态 code（新增类动作为 NULL；暂停待排为 PENDING→PENDING）',
  `to_status`            VARCHAR(32)  NULL DEFAULT NULL COMMENT '新状态 code（新增类动作为目标状态；随动作对应对象的枚举）',
  `remark`               VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注（选填）',
  `reason_type`          VARCHAR(32)  NULL DEFAULT NULL COMMENT '结构化上课异常原因 code（attendance_reason 字典 item_code）',
  `reason_detail`        VARCHAR(500) NULL DEFAULT NULL COMMENT '结构化原因补充说明',
  `reason_source_log_id` BIGINT       NULL DEFAULT NULL COMMENT '来源操作记录 ID（用于溯源，如改判/暂停关联的原始留痕）',
  `extra`                VARCHAR(500) NULL DEFAULT NULL COMMENT '扩展信息 JSON 字符串（如撤销收款时记录原收款日期、部分上课记录时长与折价）',
  `actor_id`             BIGINT       NOT NULL COMMENT '操作人教师 ID（系统任务写入时为该数据所属教师 ID）',
  `source_client`        VARCHAR(32)  NOT NULL COMMENT '来源端 code：web-admin / web-workbench / miniapp / system（仅系统定时任务使用）',
  `trace_id`             VARCHAR(64)  NULL DEFAULT NULL COMMENT '助手动作链路 ID；普通业务请求为 NULL',
  `create_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间（东八区）',
  `update_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_operation_log_object` (`object_type`, `object_id`),
  KEY `idx_css_operation_log_student_time` (`student_id`, `create_time`),
  KEY `idx_css_operation_log_teacher_time` (`teacher_id`, `create_time`),
  KEY `idx_css_operation_log_reason_source` (`reason_source_log_id`),
  KEY `idx_css_operation_log_trace` (`trace_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='操作记录';

-- 附件（操作记录图片，落本机磁盘）
CREATE TABLE `css_attachment` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`    BIGINT       NOT NULL COMMENT '上传教师 ID → css_teacher.id',
  `log_id`        BIGINT       NULL DEFAULT NULL COMMENT '关联操作记录 ID → css_operation_log.id；上传后尚未绑定操作记录时为 NULL',
  `url`           VARCHAR(255) NOT NULL COMMENT '相对访问 URL（如 /uploads/2026/12/{uuid}.png），静态映射 /uploads/** 对外提供',
  `original_name` VARCHAR(255) NOT NULL DEFAULT '' COMMENT '原始文件名',
  `content_type`  VARCHAR(100) NOT NULL DEFAULT '' COMMENT 'MIME 类型',
  `size_bytes`    BIGINT       NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
  `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_attachment_log` (`log_id`),
  KEY `idx_css_attachment_teacher` (`teacher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='附件';
