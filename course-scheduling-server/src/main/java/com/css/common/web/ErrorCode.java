package com.css.common.web;

/**
 * 全局错误码（api-contract.md §1.2）。
 * 注意：仅 40101 使用 HTTP 401，其余错误统一 HTTP 200 + 非 0 code。
 */
public enum ErrorCode {

    /** 参数校验失败（data.fieldErrors 给出字段级错误） */
    PARAM_INVALID(40001, "参数校验失败", 200),
    /** 月份/日期/时间格式非法 */
    DATE_FORMAT_INVALID(40002, "月份/日期/时间格式非法", 200),
    /** 写请求缺少或非法的 X-Source-Client */
    SOURCE_CLIENT_INVALID(40003, "写请求缺少或非法的 X-Source-Client", 200),
    /** 请求体格式非法（JSON 解析失败、类型不匹配、multipart 解析失败） */
    BODY_UNREADABLE(40004, "请求体格式非法", 200),
    /** 上传文件类型或大小不合规 */
    UPLOAD_INVALID(40005, "上传文件类型或大小不合规", 200),

    /** 未登录、令牌缺失、无效或过期（HTTP 401） */
    UNAUTHENTICATED(40101, "未登录或登录已失效", 401),
    /** 手机号或密码错误 */
    LOGIN_FAILED(40102, "手机号或密码错误", 200),
    /** 原密码错误 */
    OLD_PASSWORD_WRONG(40103, "原密码错误", 200),
    /** 微信授权失败（code 无效、已使用、微信接口异常） */
    WECHAT_AUTH_FAILED(40104, "微信授权失败，请重试", 200),
    /** 本环境未配置小程序 AppID / AppSecret，微信登录不可用 */
    WECHAT_NOT_CONFIGURED(40105, "微信登录尚未配置", 200),
    /** 手机号未注册（仅小程序绑定接口返回，用于给出「请先在电脑端注册」的明确提示） */
    WECHAT_PHONE_UNREGISTERED(40106, "该手机号尚未注册，请先在电脑端注册教师账号", 200),
    /** 公开注册未开放 */
    REGISTRATION_DISABLED(40301, "注册暂未开放", 200),

    /** 对象不存在（统一含跨教师访问） */
    NOT_FOUND(40401, "对象不存在", 200),

    /** 手机号已注册 */
    PHONE_EXISTS(40901, "手机号已注册", 200),
    /** 同一学生同一学科收费标准重复 */
    PRICE_DUPLICATE(40902, "同一学生同一学科收费标准重复", 200),
    /** 课后记录已存在（每课次最多一条） */
    NOTE_EXISTS(40903, "课后记录已存在", 200),
    /** 该微信已绑定其他教师账号 */
    WECHAT_OPENID_BOUND(40904, "该微信已绑定其他账号", 200),

    /** 状态不可流转（含暂停待排课次不可操作、非待上课不可点完成等） */
    STATE_NOT_ALLOWED(42201, "状态不可流转", 200),
    /** 课次不在可操作时间范围内（未来日期、早于上月） */
    LESSON_TIME_RANGE(42202, "课次不在可操作时间范围内", 200),
    /** 排课月份或日期超出可编辑范围（非当月/下月，或当月已过日期） */
    SCHEDULE_READONLY(42203, "排课月份或日期超出可编辑范围", 200),
    /** 收费单已生成，课次不可取消（bill_id 非空，请改调课或顺延） */
    LESSON_BILLED_CANNOT_CANCEL(42204, "收费单已生成，课次不可取消", 200),
    /** 单据当前状态不允许该操作（非未收不能标记已收、非已收不能撤销、非待退不能标记已退、非待处理不能标记已转账等） */
    DOC_STATUS_NOT_ALLOWED(42205, "单据当前状态不允许该操作", 200),
    /** 学生当前状态不允许该操作 */
    STUDENT_STATUS_NOT_ALLOWED(42206, "学生当前状态不允许该操作", 200),
    /** 纠错规则不允许（仅允许 已完成/部分上课 ↔ 请假） */
    CORRECTION_NOT_ALLOWED(42207, "纠错规则不允许", 200),
    /** 折价已入账或已转未挂账，不可改判为请假 */
    DEDUCTION_ALREADY_BILLED(42208, "折价已入账或已转未挂账，不可改判为请假", 200),
    /** 顺延待排已补/已撤销，原课次不可改判回已完成/部分上课 */
    DEFERRED_ALREADY_HANDLED(42209, "顺延待排已补/已撤销，原课次不可改判回已完成/部分上课", 200),
    /** 学生缺少学科收费标准，无法生成收费单（数据不完整） */
    PRICE_MISSING(42210, "学生缺少学科收费标准，无法生成收费单", 200),

    /** 教师助手未启用（teacher-agent-assistant 详设 6.6） */
    AGENT_DISABLED(42401, "助手未启用", 200),
    /** 当前会话或教师已有运行中的助手任务 */
    AGENT_RUN_BUSY(42402, "当前会话或教师已有运行中的助手任务，请稍后重试", 200),
    /** 今日助手使用额度已用尽 */
    AGENT_QUOTA_EXCEEDED(42403, "今日助手使用额度已用尽", 200),
    /** 助手模型未配置、熔断或调用异常 */
    AGENT_MODEL_UNAVAILABLE(42404, "助手模型服务暂不可用", 200),
    /** 动作影响摘要漂移或预期版本不匹配 */
    AGENT_ACTION_STALE(42405, "动作预览已失效，请重新发起", 200),
    /** 动作已过期 */
    AGENT_ACTION_EXPIRED(42406, "动作已过期，请重新发起", 200),
    /** 当前动作状态不允许该操作 */
    AGENT_ACTION_INVALID(42407, "当前动作状态不允许该操作", 200),
    /** 执行瞬时受阻，业务未写入，可重试同一动作 */
    AGENT_EXECUTION_RETRYABLE(42408, "执行暂时受阻，业务未写入，可重试同一动作", 200),
    /** 本次运行模型调用步数已达上限 */
    AGENT_RUN_STEP_LIMIT(42409, "助手本次处理步骤已达上限", 200),
    /** 本次运行超过总时限 */
    AGENT_RUN_TIMEOUT(42410, "助手本次处理超时", 200),
    /** 服务重启导致运行中断 */
    AGENT_RUN_INTERRUPTED(42411, "助手运行因服务重启中断，请重新发送消息", 200),
    /** clientRequestId 已被同一教师的不同请求使用 */
    AGENT_CLIENT_REQUEST_CONFLICT(42412, "clientRequestId 已被不同的请求使用", 200),
    /** 会话与当前区域不一致 */
    AGENT_CONVERSATION_AREA_MISMATCH(42413, "会话与当前区域不一致", 200),

    /** 敏感接口请求过于频繁 */
    RATE_LIMITED(42901, "请求过于频繁，请稍后重试", 200),

    /** 系统内部错误 */
    INTERNAL_ERROR(50000, "系统内部错误", 200);

    private final int code;
    private final String defaultMessage;
    private final int httpStatus;

    ErrorCode(int code, String defaultMessage, int httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    public int getCode() {
        return code;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
