-- 结构化上课异常原因只保存在操作记录；通用 remark 仍保持独立。
ALTER TABLE operation_log
    ADD COLUMN reason_type VARCHAR(32) NULL AFTER remark,
    ADD COLUMN reason_detail VARCHAR(500) NULL AFTER reason_type,
    ADD COLUMN reason_source_log_id BIGINT NULL AFTER reason_detail,
    ADD KEY idx_operation_log_reason_source (reason_source_log_id);

-- 顺延原日期：留痕/补课保留，暂停恢复时在清空 lesson_date 前复制。
ALTER TABLE lesson
    ADD COLUMN deferred_from_date DATE NULL AFTER origin_lesson_id,
    ADD KEY idx_lesson_origin_type (origin_type, origin_lesson_id);

-- 只回填能从来源链追溯的记录；历史暂停恢复没有来源时保持 NULL，由界面显示“原日期未知”。
UPDATE lesson d
JOIN lesson o ON o.id = d.origin_lesson_id AND o.teacher_id = d.teacher_id
SET d.deferred_from_date = o.lesson_date
WHERE d.status IN ('DEFERRED_PENDING', 'DEFERRED_SCHEDULED')
  AND d.deferred_from_date IS NULL
  AND o.lesson_date IS NOT NULL;
