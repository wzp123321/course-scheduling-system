-- ============================================================================
-- 学生与课程模块 · v1.0
-- ============================================================================

-- 学生档案（纯档案，不做物理删除；不存 teacher_id 与课时余额）
CREATE TABLE `css_student` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`         VARCHAR(32)  NOT NULL COMMENT '学生姓名',
  `gender`       VARCHAR(16)  NOT NULL DEFAULT '' COMMENT '性别 code：MALE / FEMALE / UNKNOWN / 空串（未填）',
  `grade_code`   VARCHAR(32)  NOT NULL COMMENT '年级：grade 字典 item_code',
  `address`      VARCHAR(126) NOT NULL DEFAULT '' COMMENT '家庭住址',
  `province_code`   VARCHAR(12) NOT NULL DEFAULT '' COMMENT '省份行政区划代码（css_region.code）',
  `province_name`   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '省份名称',
  `city_code`       VARCHAR(12) NOT NULL DEFAULT '' COMMENT '城市行政区划代码（css_region.code）',
  `city_name`       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '城市名称',
  `district_code`   VARCHAR(12) NOT NULL DEFAULT '' COMMENT '区县行政区划代码（css_region.code）',
  `district_name`   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '区县名称',
  `parent_name`  VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '家长联系人（选填）',
  `parent_phone` VARCHAR(20)  NOT NULL DEFAULT '' COMMENT '家长电话（选填）',
  `school`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '就读学校（选填）',
  `remark`       VARCHAR(255) NOT NULL DEFAULT '' COMMENT '备注（选填）',
  `status`       VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE' COMMENT '在读状态 code：ACTIVE 在读 / PAUSED 暂停 / CLOSED 结课 / WITHDRAWN 退课',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_student_name` (`name`),
  KEY `idx_css_student_status` (`status`),
  KEY `idx_css_student_grade_code` (`grade_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生档案';

-- 学生分学科收费标准（一名学生每学科一条，改价只影响之后新生成的收费单）
CREATE TABLE `css_student_price` (
  `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  `student_id`  BIGINT   NOT NULL COMMENT '学生 ID → css_student.id',
  `subject_id`  BIGINT   NOT NULL COMMENT '学科 ID → css_subject.id',
  `unit_price`  INT      NOT NULL COMMENT '单价（分/节）',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_student_price` (`student_id`, `subject_id`),
  KEY `idx_css_student_price_subject` (`subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生分学科收费标准';

-- 课程：承载 teacher+student+subject 归属，带状态与轮次，只由 StudentStateService 改写
CREATE TABLE `css_course` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`  BIGINT      NOT NULL COMMENT '教师 ID → css_teacher.id（数据隔离根）',
  `student_id`  BIGINT      NOT NULL COMMENT '学生 ID → css_student.id',
  `subject_id`  BIGINT      NOT NULL COMMENT '学科 ID → css_subject.id',
  `status`      VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '课程状态 code：ACTIVE 在读 / CLOSED 结课',
  `round`       INT         NOT NULL DEFAULT 1 COMMENT '课程轮次：建档为 1，每次复课 +1',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_course_student_subject_round` (`student_id`, `subject_id`, `round`),
  KEY `idx_css_course_teacher_student` (`teacher_id`, `student_id`),
  KEY `idx_css_course_teacher_subject_status` (`teacher_id`, `subject_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程';
