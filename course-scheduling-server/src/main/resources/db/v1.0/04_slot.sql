-- ============================================================================
-- 时段模板模块 · v1.0
-- ============================================================================

-- 教师时段模板（可删改；不设停用；删除不影响已生成课次的时段快照）
CREATE TABLE `css_slot` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`  BIGINT      NOT NULL COMMENT '教师 ID → css_teacher.id',
  `name`        VARCHAR(20) NOT NULL COMMENT '时段名称（如 上午）',
  `start_time`  TIME        NOT NULL COMMENT '开始时间（HH:mm）',
  `end_time`    TIME        NOT NULL COMMENT '结束时间（HH:mm，必须大于开始时间）',
  `sort_order`  INT         NOT NULL DEFAULT 0 COMMENT '排序值（升序，决定排课网格列顺序）',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_slot_teacher_sort` (`teacher_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教师时段模板';
