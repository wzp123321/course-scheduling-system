-- ============================================================================
-- 教师助手模块 · v1.0
-- JSON 结构统一存 LONGTEXT（tool_route_json 为 TEXT），由应用层 Jackson 校验和读写。
-- ============================================================================

-- 助手会话（按教师 + 区域隔离；区域创建后不可变）
CREATE TABLE `css_agent_conversation` (
  `id`                       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`               BIGINT       NOT NULL COMMENT '教师 ID（唯一数据归属）',
  `area`                     VARCHAR(16)  NOT NULL COMMENT '区域 code：admin / workbench',
  `title`                    VARCHAR(200) NOT NULL DEFAULT '' COMMENT '会话标题（由首条用户消息截取；清理时置空串）',
  `summary`                  LONGTEXT     NULL COMMENT '较早轮次摘要（模型生成；可清空）',
  `summary_until_message_id` BIGINT       NULL DEFAULT NULL COMMENT '摘要已覆盖到的最大 css_agent_message.id',
  `summary_updated_at`       DATETIME     NULL DEFAULT NULL COMMENT '摘要最近生成时间',
  `purged_at`                DATETIME     NULL DEFAULT NULL COMMENT '正文保留期清理时间；非空表示正文已清理、对助手历史不可见',
  `create_time`              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最近活动时间（追加消息/动作时显式 touch）',
  PRIMARY KEY (`id`),
  KEY `idx_css_agent_conversation_teacher_area_updated` (`teacher_id`, `area`, `update_time`),
  KEY `idx_css_agent_conversation_updated` (`update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手会话';

-- 助手消息（正文可清空；meta_json 保存澄清候选/隐私提示）
CREATE TABLE `css_agent_message` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_id` BIGINT       NOT NULL COMMENT '会话 ID → css_agent_conversation.id',
  `run_id`          BIGINT       NULL DEFAULT NULL COMMENT '所属运行 ID → css_agent_run.id；历史手工消息可为空，动作结果复用原运行',
  `teacher_id`      BIGINT       NOT NULL COMMENT '教师 ID（冗余，保证按教师隔离）',
  `role`            VARCHAR(16)  NOT NULL COMMENT '消息角色：USER / ASSISTANT / ACTION_RESULT',
  `content`         LONGTEXT     NOT NULL COMMENT '展示文本（助手最终回答/动作结果摘要）；清理时置空串',
  `meta_json`       LONGTEXT     NULL COMMENT '结构化元数据：澄清候选项、敏感内容提示等；清理时置 NULL',
  `action_id`       BIGINT       NULL DEFAULT NULL COMMENT 'ACTION_RESULT 关联动作 ID → css_agent_action.id',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_agent_message_conv_id` (`conversation_id`, `id`),
  KEY `idx_css_agent_message_run` (`run_id`),
  KEY `idx_css_agent_message_teacher_created` (`teacher_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手消息';

-- 助手运行（running_conversation_id 为生成列：同一会话最多一行 RUNNING）
CREATE TABLE `css_agent_run` (
  `id`                       BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_id`          BIGINT        NOT NULL COMMENT '会话 ID → css_agent_conversation.id',
  `teacher_id`               BIGINT        NOT NULL COMMENT '教师 ID',
  `area`                     VARCHAR(16)   NOT NULL COMMENT '区域 code：admin / workbench',
  `status`                   VARCHAR(24)   NOT NULL COMMENT '运行状态：RUNNING / WAITING_CONFIRMATION / COMPLETED / FAILED / CANCELLED',
  `client_request_id`        VARCHAR(64)   NOT NULL COMMENT '客户端幂等 ID（同一教师内唯一）',
  `context_json`             LONGTEXT      NULL COMMENT '经白名单校验后的页面上下文；可清空',
  `tool_route_json`          TEXT          NULL COMMENT '模型调用实际下发的工具路由记录 JSON（累计）：{"version":1,"calls":[{"step":1,"stage":"INITIAL|EXPANSION_1|EXPANSION_2|FULL|EXPLAIN_ONLY","mode":"selective|full","groups":["STUDENT"],"toolNames":["student_search"],"reason":"..."}]}；单 run 上限 16KB，仅工具名/分组/阶段/原因码，不含模型输入原文或敏感字段；保留期不清空',
  `model`                    VARCHAR(128)  NOT NULL DEFAULT '' COMMENT '实际调用的模型名',
  `prompt_version`           VARCHAR(32)   NOT NULL COMMENT '系统提示版本',
  `tool_schema_version`      VARCHAR(32)   NOT NULL COMMENT '工具 schema 版本',
  `prompt_tokens`            INT           NOT NULL DEFAULT 0 COMMENT '累计输入 token（含摘要调用）',
  `completion_tokens`        INT           NOT NULL DEFAULT 0 COMMENT '累计输出 token（含摘要调用）',
  `total_tokens`             INT           NOT NULL DEFAULT 0 COMMENT '累计总 token（含摘要调用）',
  `reserved_tokens`          INT           NOT NULL DEFAULT 0 COMMENT '当前模型调用预留 token（未结算；终态/恢复时清零）',
  `model_calls`              INT           NOT NULL DEFAULT 0 COMMENT '模型调用次数（含重试成功调用）',
  `step_count`               INT           NOT NULL DEFAULT 0 COMMENT '已执行的模型/工具循环步数',
  `cancel_requested`         TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '取消标记：0 否 / 1 是；由运行循环在安全点感知',
  `error_code`               VARCHAR(32)   NULL DEFAULT NULL COMMENT '终态错误枚举名，如 AGENT_RUN_TIMEOUT / AGENT_RUN_INTERRUPTED',
  `error_message`            VARCHAR(500)  NULL DEFAULT NULL COMMENT '面向用户的错误摘要（不含密钥/提示原文）；可清空',
  `final_message_id`         BIGINT        NULL DEFAULT NULL COMMENT '最终助手消息 ID → css_agent_message.id',
  `started_at`               DATETIME      NULL DEFAULT NULL COMMENT '实际开始执行时间',
  `finished_at`              DATETIME      NULL DEFAULT NULL COMMENT '进入终态时间',
  `create_time`              DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`              DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `running_conversation_id`  BIGINT GENERATED ALWAYS AS (IF(`status` = 'RUNNING', `conversation_id`, NULL)) STORED COMMENT '生成列：仅 RUNNING 时等于 conversation_id，用于唯一约束',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_agent_run_client_request` (`teacher_id`, `client_request_id`),
  UNIQUE KEY `uk_css_agent_run_running_conversation` (`running_conversation_id`),
  KEY `idx_css_agent_run_conv_created` (`conversation_id`, `create_time`),
  KEY `idx_css_agent_run_teacher_status` (`teacher_id`, `status`),
  KEY `idx_css_agent_run_teacher_created` (`teacher_id`, `create_time`),
  KEY `idx_css_agent_run_status_created` (`status`, `create_time`),
  KEY `idx_css_agent_run_created` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手运行';

-- 助手运行事件（用于 SSE 补发）
CREATE TABLE `css_agent_run_event` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `run_id`       BIGINT       NOT NULL COMMENT '运行 ID → css_agent_run.id',
  `seq`          INT          NOT NULL COMMENT '运行内序号，从 1 连续递增',
  `event_type`   VARCHAR(32)  NOT NULL COMMENT '事件类型',
  `payload_json` LONGTEXT     NOT NULL COMMENT '事件载荷 JSON（不含完整模型输入输出/密钥）',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '持久化时间（东八区）',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_css_agent_run_event_run_seq` (`run_id`, `seq`),
  KEY `idx_css_agent_run_event_created` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手运行事件';

-- 助手工具调用审计（只记元数据和对象 ID，不存参数/结果原文）
CREATE TABLE `css_agent_tool_call` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `run_id`           BIGINT       NOT NULL COMMENT '运行 ID → css_agent_run.id',
  `provider_call_id` VARCHAR(128) NOT NULL DEFAULT '' COMMENT '模型返回的 tool_call.id（非唯一，仅关联）',
  `tool_name`        VARCHAR(64)  NOT NULL COMMENT '工具名（稳定英文名）',
  `tool_type`        VARCHAR(16)  NOT NULL COMMENT '工具类型：READ_ONLY / PREPARE / GUIDE',
  `tool_group`       VARCHAR(16)  NOT NULL COMMENT '工具分组：STUDENT / TEACHING / FINANCE / WORKBENCH / GUIDANCE',
  `status`           VARCHAR(16)  NOT NULL COMMENT '执行状态：RUNNING / SUCCEEDED / FAILED',
  `arguments_digest` CHAR(64)     NULL DEFAULT NULL COMMENT '规范化入参 SHA-256（不存原文）',
  `object_ids_json`  VARCHAR(500) NULL DEFAULT NULL COMMENT '必要对象 ID JSON 数组（业务对象 ID，不含文本）',
  `data_categories`  VARCHAR(255) NULL DEFAULT NULL COMMENT '涉及数据类别，逗号分隔，如 PARENT_PHONE,ADDRESS,LESSON_NOTE',
  `duration_ms`      INT          NULL DEFAULT NULL COMMENT '耗时（毫秒）',
  `error_code`       VARCHAR(32)  NULL DEFAULT NULL COMMENT '工具内部错误码或业务错误枚举名',
  `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
  `finished_at`      DATETIME     NULL DEFAULT NULL COMMENT '结束时间',
  `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_agent_tool_call_run` (`run_id`, `id`),
  KEY `idx_css_agent_tool_call_created` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手工具调用审计';

-- 助手动作（预览/确认/结果）
CREATE TABLE `css_agent_action` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `run_id`          BIGINT       NOT NULL COMMENT '生成该动作的运行 ID → css_agent_run.id',
  `conversation_id` BIGINT       NOT NULL COMMENT '会话 ID → css_agent_conversation.id',
  `teacher_id`      BIGINT       NOT NULL COMMENT '动作所有者教师 ID',
  `area`            VARCHAR(16)  NOT NULL COMMENT '区域 code：admin / workbench（执行 SourceClient 由此确定）',
  `mode`            VARCHAR(16)  NOT NULL COMMENT '模式：EXECUTABLE / GUIDED',
  `kind`            VARCHAR(48)  NOT NULL COMMENT '动作类型 code，如 LESSON_PARTIAL / BILL_MARK_PAID / STUDENT_WITHDRAW',
  `target_type`     VARCHAR(32)  NOT NULL COMMENT '最小审计目标类型：STUDENT / SLOT / SCHEDULE / LESSON / BILL / REFUND / REFUND_PENDING / GUIDE / BATCH_BILLS / BATCH_STUDENTS',
  `target_id`       BIGINT       NULL DEFAULT NULL COMMENT '目标对象 ID；批量/纯引导可为 NULL',
  `payload_json`    LONGTEXT     NULL COMMENT '规范化动作载荷（无模型自由文本）；可清空',
  `preview_json`    LONGTEXT     NULL COMMENT '服务端生成的用户可见预览（含前后值/影响/警告/引导链接）；可清空',
  `revision`        CHAR(64)     NOT NULL COMMENT 'SHA-256(kind + 规范化 payload + preview/tool 版本)',
  `impact_digest`   CHAR(64)     NOT NULL COMMENT '用户可见影响快照的 SHA-256，用于确认时漂移检测',
  `status`          VARCHAR(16)  NOT NULL COMMENT '动作状态；可执行终态见上方；GUIDED 使用 GUIDE_ONLY',
  `expires_at`      DATETIME     NULL DEFAULT NULL COMMENT 'EXECUTABLE 过期时间（默认创建后 10 分钟）；GUIDED 为 NULL',
  `confirmed_at`    DATETIME     NULL DEFAULT NULL COMMENT '首次确认受理时间',
  `executed_at`     DATETIME     NULL DEFAULT NULL COMMENT '执行终态时间',
  `result_json`     LONGTEXT     NULL COMMENT '执行结果（summary/fields/objects/schedule 等）；可清空',
  `error_code`      VARCHAR(32)  NULL DEFAULT NULL COMMENT '失败错误枚举名（含业务错误名或 AGENT_ACTION_STALE 等）',
  `error_message`   VARCHAR(500) NULL DEFAULT NULL COMMENT '失败提示（不含密钥/模型输入原文）；可清空',
  `trace_id`        VARCHAR(64)  NOT NULL COMMENT '固定链路 ID，同时写入该次业务写入的 css_operation_log.trace_id',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_css_agent_action_run` (`run_id`),
  KEY `idx_css_agent_action_conv` (`conversation_id`, `id`),
  KEY `idx_css_agent_action_teacher_status` (`teacher_id`, `status`),
  KEY `idx_css_agent_action_status_expires` (`status`, `expires_at`),
  KEY `idx_css_agent_action_trace` (`trace_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='助手动作';
