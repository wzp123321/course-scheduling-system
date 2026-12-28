-- ============================================================================
-- 学科模块 · v1.0
-- ============================================================================

-- 学科字典（无增删改接口）
CREATE TABLE `css_subject` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(32) NOT NULL COMMENT '学科名称（如 语文）',
  `enabled`     TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '启用状态：1 启用，0 停用（停用仅影响排课选择器）',
  `sort_order`  INT         NOT NULL DEFAULT 0 COMMENT '排序值（升序）',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_subject_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学科字典';

-- 种子数据：学科字典写入一条启用的「语文」（启用状态 1，排序 1）
INSERT INTO `css_subject` (`name`, `enabled`, `sort_order`) VALUES ('语文', 1, 1);
