-- ============================================================================
-- 教师认证模块 · v1.0
-- 约定：统一前缀 css_；公共字段 id + create_time + update_time；
--       索引命名 idx_css_{表}_{字段} / uk_css_{表}_{字段}；InnoDB + utf8mb4_unicode_ci。
-- ============================================================================

-- 教师账号与画像（不提供注销/删除）
CREATE TABLE `css_teacher` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone`             VARCHAR(20)  NOT NULL COMMENT '手机号（主账号，全局唯一）',
  `password_hash`     VARCHAR(100) NOT NULL COMMENT '密码加盐哈希（BCrypt）',
  `name`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '姓名/称呼（画像字段）',
  `city`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '所在城市（画像字段，仅展示）',
  `profile_completed` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '画像是否已完善：0 否（首次登录引导填写），1 是',
  `last_login_at`     DATETIME     NULL DEFAULT NULL COMMENT '最近登录时间',
  `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_teacher_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教师账号与画像';
