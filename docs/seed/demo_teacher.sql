-- 本地演示教师账号（仅用于开发库）：13800138000 / password1
-- 演示数据 demo_data.sql 默认归属 css_teacher.id = 1，导入顺序：demo_teacher.sql → demo_data.sql。
SET NAMES utf8mb4;
INSERT INTO `css_teacher`
  (`id`, `phone`, `password_hash`, `name`, `city`, `profile_completed`, `last_login_at`, `create_time`, `update_time`)
VALUES
  (1, '13800138000', '$2a$10$Df5ThKNXLRG.f5kxNWBaOu022zDjWehd.8aT5QHENUjzmtQQC8fWy',
   '李老师', '上海市', 1, NOW(), NOW(), NOW())
ON DUPLICATE KEY UPDATE
  `password_hash` = VALUES(`password_hash`),
  `name` = VALUES(`name`),
  `city` = VALUES(`city`),
  `profile_completed` = 1,
  `update_time` = NOW();
