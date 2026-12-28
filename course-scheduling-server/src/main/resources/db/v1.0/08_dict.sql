-- ============================================================================
-- 公共数据字典模块 · v1.0
-- 目前只开放 grade / attendance_reason 两类，没有写入接口。
-- ============================================================================

CREATE TABLE `css_dict_item` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `dict_type`   VARCHAR(32) NOT NULL COMMENT '字典类型：grade 年级 / attendance_reason 上课异常原因',
  `item_code`   VARCHAR(64) NOT NULL COMMENT '字典项 code（业务表存此值）',
  `label`       VARCHAR(64) NOT NULL COMMENT '展示名称',
  `sort_order`  INT         NOT NULL DEFAULT 0 COMMENT '排序值（升序）',
  `enabled`     TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '启用状态：1 启用，0 停用',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_dict_item_type_code` (`dict_type`, `item_code`),
  KEY `idx_css_dict_item_type_sort` (`dict_type`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公共数据字典项';

INSERT INTO `css_dict_item` (`dict_type`, `item_code`, `label`, `sort_order`, `enabled`) VALUES
    ('grade', 'PRIMARY_1', '一年级', 10, 1),
    ('grade', 'PRIMARY_2', '二年级', 20, 1),
    ('grade', 'PRIMARY_3', '三年级', 30, 1),
    ('grade', 'PRIMARY_4', '四年级', 40, 1),
    ('grade', 'PRIMARY_5', '五年级', 50, 1),
    ('grade', 'PRIMARY_6', '六年级', 60, 1),
    ('grade', 'JUNIOR_1', '初一', 70, 1),
    ('grade', 'JUNIOR_2', '初二', 80, 1),
    ('grade', 'JUNIOR_3', '初三', 90, 1),
    ('grade', 'SENIOR_1', '高一', 100, 1),
    ('grade', 'SENIOR_2', '高二', 110, 1),
    ('grade', 'SENIOR_3', '高三', 120, 1),
    ('attendance_reason', 'ILLNESS', '生病', 10, 1),
    ('attendance_reason', 'FAMILY', '家里有事', 20, 1),
    ('attendance_reason', 'WEATHER', '天气', 30, 1),
    ('attendance_reason', 'OTHER', '其他', 40, 1);
