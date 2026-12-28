-- 教师账号安全加固：新增 token_version / deleted_at（幂等，可执行多次）
-- 已有库执行本脚本后重启后端；新库按 db/v1.0/*.sql 建表，无需执行本脚本。
SET @col_token_version = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'css_teacher' AND COLUMN_NAME = 'token_version'
);
SET @sql = IF(@col_token_version = 0,
  'ALTER TABLE `css_teacher` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT ''令牌版本；注销时自增使旧 JWT 立即失效'' AFTER `last_login_at`',
  'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_deleted_at = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'css_teacher' AND COLUMN_NAME = 'deleted_at'
);
SET @sql = IF(@col_deleted_at = 0,
  'ALTER TABLE `css_teacher` ADD COLUMN `deleted_at` DATETIME NULL DEFAULT NULL COMMENT ''账号注销时间；非空表示已注销，禁止登录与访问'' AFTER `token_version`',
  'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
