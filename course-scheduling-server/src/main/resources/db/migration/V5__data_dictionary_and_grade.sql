-- 公共数据字典：目前只开放 grade / attendance_reason 两类，没有写入接口。
CREATE TABLE IF NOT EXISTS dict_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dict_type VARCHAR(32) NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    label VARCHAR(64) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dict_item_type_code (dict_type, item_code),
    KEY idx_dict_item_type_sort (dict_type, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO dict_item (dict_type, item_code, label, sort_order, enabled) VALUES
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
    ('attendance_reason', 'OTHER', '其他', 40, 1)
ON DUPLICATE KEY UPDATE label = VALUES(label), sort_order = VALUES(sort_order);

ALTER TABLE student
    ADD COLUMN grade_code VARCHAR(32) NULL AFTER gender,
    ADD KEY idx_student_grade_code (grade_code),
    MODIFY COLUMN grade VARCHAR(16) NULL DEFAULT NULL COMMENT '旧年级文本：仅迁移回滚保留，应用不再读写';

-- 旧文本中的七年级/八年级/九年级是初一到初三的同义写法，一并迁移。
UPDATE student
SET grade_code = CASE TRIM(grade)
    WHEN '一年级' THEN 'PRIMARY_1'
    WHEN '二年级' THEN 'PRIMARY_2'
    WHEN '三年级' THEN 'PRIMARY_3'
    WHEN '四年级' THEN 'PRIMARY_4'
    WHEN '五年级' THEN 'PRIMARY_5'
    WHEN '六年级' THEN 'PRIMARY_6'
    WHEN '七年级' THEN 'JUNIOR_1'
    WHEN '初一' THEN 'JUNIOR_1'
    WHEN '八年级' THEN 'JUNIOR_2'
    WHEN '初二' THEN 'JUNIOR_2'
    WHEN '九年级' THEN 'JUNIOR_3'
    WHEN '初三' THEN 'JUNIOR_3'
    WHEN '高一' THEN 'SENIOR_1'
    WHEN '高二' THEN 'SENIOR_2'
    WHEN '高三' THEN 'SENIOR_3'
    ELSE NULL
END
WHERE grade_code IS NULL;

-- 未知的旧年级不能丢：每种原始文本生成一个已启用的历史字典项，排在标准年级之后。
INSERT INTO dict_item (dict_type, item_code, label, sort_order, enabled)
SELECT 'grade',
       CONCAT('LEGACY_', UPPER(SUBSTRING(MD5(src.text_value), 1, 10))),
       src.text_value,
       900 + ROW_NUMBER() OVER (ORDER BY src.text_value),
       1
FROM (
    SELECT DISTINCT CASE WHEN TRIM(s.grade) = '' THEN '未填写' ELSE TRIM(s.grade) END AS text_value
    FROM student s
    WHERE s.grade_code IS NULL AND s.grade IS NOT NULL
) src
WHERE NOT EXISTS (
    SELECT 1 FROM dict_item d
    WHERE d.dict_type = 'grade' AND d.label = src.text_value
)
ON DUPLICATE KEY UPDATE label = VALUES(label);

UPDATE student s
JOIN dict_item d ON d.dict_type = 'grade'
    AND d.label = CASE WHEN TRIM(s.grade) = '' THEN '未填写' ELSE TRIM(s.grade) END
SET s.grade_code = d.item_code
WHERE s.grade_code IS NULL;

ALTER TABLE student
    MODIFY COLUMN grade_code VARCHAR(32) NOT NULL COMMENT 'grade 字典 item_code';
