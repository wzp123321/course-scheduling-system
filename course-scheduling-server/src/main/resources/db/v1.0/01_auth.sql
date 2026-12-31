-- ============================================================================
-- 教师认证模块 · v1.0
-- 约定：统一前缀 css_；公共字段 id + create_time + update_time；
--       索引命名 idx_css_{表}_{字段} / uk_css_{表}_{字段}；InnoDB + utf8mb4_unicode_ci。
-- ============================================================================

-- 教师账号与画像（注销为软删除，账号停用且全部令牌立即失效）
CREATE TABLE `css_teacher` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone`             VARCHAR(20)  NOT NULL COMMENT '手机号（主账号，全局唯一）',
  `openid`            VARCHAR(64)  NULL DEFAULT NULL COMMENT '微信小程序 openid（附属标识，可空唯一）',
  `password_hash`     VARCHAR(100) NOT NULL COMMENT '密码加盐哈希（BCrypt）',
  `name`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '姓名/称呼（画像字段）',
  `city`              VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '所在城市（画像字段，仅展示）',
  `profile_completed` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '画像是否已完善：0 否（首次登录引导填写），1 是',
  `last_login_at`     DATETIME     NULL DEFAULT NULL COMMENT '最近登录时间',
  `token_version`     INT          NOT NULL DEFAULT 0 COMMENT '令牌版本；注销时自增使旧 JWT 立即失效',
  `deleted_at`        DATETIME     NULL DEFAULT NULL COMMENT '账号注销时间；非空表示已注销，禁止登录与访问',
  `admin_checklist_dismissed_at` DATETIME NULL DEFAULT NULL COMMENT '管理端新手清单「不再显示」时间；NULL 未关闭',
  `workbench_guide_seen_at`      DATETIME NULL DEFAULT NULL COMMENT '工作台首次指引已读时间；NULL 未读',
  `miniapp_guide_seen_at`        DATETIME NULL DEFAULT NULL COMMENT '小程序首次导览已读时间；NULL 未读',
  `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_teacher_phone` (`phone`),
  UNIQUE KEY `uk_css_teacher_openid` (`openid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教师账号与画像';
