package com.css.agent.config;

import com.css.agent.tool.AgentToolRouteMode;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 教师助手配置：app.agent.*（默认关闭）。
 * <p>环境变量按 Spring 宽松绑定映射，例如 {@code app.agent.base-url} → {@code APP_AGENT_BASE_URL}，
 * {@code allowed-base-urls} 用逗号分隔。密钥只在服务端配置，不写入前端、仓库或日志。</p>
 * <p>绑定本身不因缺少密钥或端点不在白名单而失败（主应用必须可启动）；
 * {@link #modelConfigIssue()} / {@link #isModelConfigured()} 供运行态配置/创建运行前判定，
 * 原因常量见本类 {@code REASON_*}。</p>
 */
@Data
@Validated
@ConfigurationProperties(prefix = "app.agent")
@ToString(exclude = "apiKey")
public class AgentProperties {

    /** 功能开关关闭（enabled=false）。 */
    public static final String REASON_DISABLED = "DISABLED_BY_CONFIG";
    /** 模型配置不完整：baseUrl/apiKey/model 缺失或 baseUrl 不合法。 */
    public static final String REASON_MODEL_CONFIG_INCOMPLETE = "MODEL_CONFIG_INCOMPLETE";
    /** baseUrl 规范化后不在 allowedBaseUrls 白名单内。 */
    public static final String REASON_ENDPOINT_NOT_ALLOWED = "ENDPOINT_NOT_ALLOWED";

    /** 功能开关；默认关闭。 */
    private boolean enabled = false;

    /** OpenAI 兼容端点前缀；只允许 http/https，无 userinfo/query/fragment。 */
    private String baseUrl = "";

    /** 模型 API 密钥；只用于 Authorization: Bearer，日志/toString 必须脱敏。 */
    private String apiKey = "";

    /** 请求模型名；必须非空才可运行。 */
    private String model = "";

    /** 精确规范化 URL 白名单；不在白名单拒绝调用，不跟随重定向。 */
    private List<String> allowedBaseUrls = new ArrayList<>();

    /** 模型 HTTP 连接超时（毫秒）。 */
    @Min(1)
    private int connectTimeoutMs = 5000;

    /** 单次模型请求 read timeout（毫秒）。 */
    @Min(1)
    private int modelTimeoutMs = 30000;

    /** 流式文本增量聚合字符阈值，先到者触发推送。 */
    @Min(1)
    private int streamFlushChars = 32;

    /** 流式文本增量聚合时间间隔（毫秒），先到者触发推送。 */
    @Min(1)
    private int streamFlushIntervalMs = 80;

    /** 每 run 模型调用步数上限。 */
    @Min(1)
    private int maxSteps = 8;

    /** 每 run 总时限（秒）。 */
    @Min(1)
    private int maxRunSeconds = 90;

    /** 单次模型请求 max_tokens。 */
    @Min(1)
    private int maxOutputTokens = 1024;

    /** 模型温度。 */
    @DecimalMin("0.0")
    @DecimalMax("2.0")
    private double temperature = 0.2;

    /** 仅瞬时模型错误重试次数（不含首次）。 */
    @Min(0)
    private int maxRetries = 1;

    /** 重试退避基数（毫秒）。 */
    @Min(0)
    private int retryBackoffMs = 300;

    /** 连续模型失败达到阈值后打开熔断。 */
    @Min(1)
    private int circuitFailureThreshold = 5;

    /** 熔断打开时长（秒）。 */
    @Min(1)
    private int circuitOpenSeconds = 60;

    /** 可执行动作有效期（秒），默认 10 分钟。 */
    @Min(1)
    private int actionTtlSeconds = 600;

    /** 助手正文/上下文/事件/工具明细保留天数。 */
    @Min(1)
    private int retentionDays = 30;

    /** 每教师每日受理 run 数（含失败/取消，创建日东八区）。 */
    @Min(0)
    private int dailyRunQuota = 100;

    /** 每教师每日总 token 上限（含摘要）。 */
    @Min(0)
    private int dailyTokenQuota = 200000;

    /** 每教师同时 RUNNING 上限。 */
    @Min(1)
    private int maxConcurrentRunsPerTeacher = 1;

    /** 运行线程数。 */
    @Min(1)
    private int maxConcurrentRuns = 4;

    /** 有界等待队列长度。 */
    @Min(0)
    private int runQueueCapacity = 20;

    /** 单 run 同时 SSE 订阅上限。 */
    @Min(1)
    private int maxSseSubscribersPerRun = 3;

    /** SseEmitter 超时（毫秒），兜底清理连接。 */
    @Min(1)
    private int sseTimeoutMs = 180000;

    /** SSE 心跳间隔（毫秒）。 */
    @Min(1)
    private int heartbeatMs = 15000;

    /** 过期动作扫描间隔（毫秒）。 */
    @Min(1)
    private int expiryScanMs = 60000;

    /** 用户消息最大字符数；DTO 与 DB 双重限制。 */
    @Min(1)
    private int maxMessageChars = 4000;

    /** 始终原样保留的最近消息数。 */
    @Min(0)
    private int historyRecentMessages = 12;

    /** 未摘要消息数触发阈值。 */
    @Min(1)
    private int historyTriggerMessages = 30;

    /** 送入模型的历史字符预算。 */
    @Min(1)
    private int historyMaxChars = 24000;

    /** 单条历史消息送入模型的最大字符。 */
    @Min(1)
    private int historyMessageMaxChars = 4000;

    /** 摘要正文上限（字符）。 */
    @Min(1)
    private int summaryMaxChars = 2000;

    /** 摘要调用 max_tokens。 */
    @Min(1)
    private int summaryMaxTokens = 512;

    /** 每 run 摘要调用上限。 */
    @Min(0)
    private int summaryMaxCallsPerRun = 2;

    /** 单次摘要最多输入消息数。 */
    @Min(1)
    private int summaryChunkMessages = 40;

    /** 单次摘要输入字符预算。 */
    @Min(1)
    private int summaryInputMaxChars = 16000;

    /** 单个模型响应工具调用上限。 */
    @Min(1)
    private int maxToolCallsPerModelResponse = 8;

    /** 每 run 工具调用上限。 */
    @Min(0)
    private int maxToolCallsPerRun = 24;

    /** ToolOutcome 序列化后的硬上限（字符）。 */
    @Min(1)
    private int toolResultMaxChars = 12000;

    /** 聚合列表项上限。 */
    @Min(1)
    private int toolResultMaxItems = 30;

    /** 引导卡最多链接数。 */
    @Min(0)
    private int maxGuideLinks = 50;

    /** 工具路由模式；默认 selective 按需下发，full 恢复 v1 全量下发（等价验证/故障回退）。 */
    private AgentToolRouteMode toolRoutingMode = AgentToolRouteMode.SELECTIVE;

    /** 每次运行最多补发次数；0 关闭补发，上限 2 与 EXPANSION_1/2 阶段枚举一致。 */
    @Min(0)
    @Max(2)
    private int toolRouteMaxExpansions = 2;

    /** 澄清候选有效期（秒）；超过后候选失效。 */
    @Min(1)
    @Max(86400)
    private int clarificationTtlSeconds = 600;

    /** 澄清候选可沿用的最大轮次差；1 表示仅紧邻下一轮，0 表示禁用候选复用。 */
    @Min(0)
    @Max(20)
    private int clarificationMaxTurns = 1;

    /** 系统提示版本，写入 run；留空时由 system-prompt.txt 内容指纹派生（见 AgentPromptTemplate）。 */
    private String promptVersion = "";

    /** 摘要提示版本。 */
    @NotBlank
    private String summaryPromptVersion = "teacher-agent-summary-v1";

    /** 工具 schema 版本，写入 run、参与 revision；留空时由已注册工具定义内容指纹派生（见 AgentToolRegistry）。 */
    private String toolSchemaVersion = "";

    /** 预览/影响快照版本，参与 revision。 */
    @NotBlank
    private String previewSchemaVersion = "agent-preview-v1";

    /**
     * 模型配置是否完备且端点被允许。
     * <p>仅做本地配置判定，不发起任何网络调用；不依赖 {@code enabled}。</p>
     */
    public boolean isModelConfigured() {
        return modelConfigIssue() == null;
    }

    /**
     * 模型配置问题原因；null 表示可使用。
     * <p>返回固定原因 code，不包含密钥或完整 URL。</p>
     */
    public String modelConfigIssue() {
        if (isBlank(apiKey) || isBlank(model)) {
            return REASON_MODEL_CONFIG_INCOMPLETE;
        }
        String normalized = normalizedBaseUrl();
        if (normalized == null) {
            return REASON_MODEL_CONFIG_INCOMPLETE;
        }
        if (!normalizedAllowedBaseUrls().contains(normalized)) {
            return REASON_ENDPOINT_NOT_ALLOWED;
        }
        return null;
    }

    /** 当前 baseUrl 规范化后的值；不合法/为空时为 null。 */
    public String normalizedBaseUrl() {
        return normalizeBaseUrl(baseUrl);
    }

    /** 规范化后的非空端点白名单（非法项忽略）。 */
    public Set<String> normalizedAllowedBaseUrls() {
        Set<String> normalized = new LinkedHashSet<>();
        if (allowedBaseUrls != null) {
            for (String candidate : allowedBaseUrls) {
                String value = normalizeBaseUrl(candidate);
                if (value != null) {
                    normalized.add(value);
                }
            }
        }
        return normalized;
    }

    /**
     * 归一化端点前缀：trim、scheme/host 小写、去掉默认端口与末尾斜杠；
     * 拒绝非 http/https、带 userinfo/query/fragment、缺少 host 或非法端口的 URL。
     * 不追加 {@code /chat/completions}（由模型适配器拼接），也不从模型响应读取 URL。
     */
    public static String normalizeBaseUrl(String raw) {
        if (isBlank(raw)) {
            return null;
        }
        try {
            URI uri = new URI(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return null;
            }
            if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return null;
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            int port = uri.getPort();
            if (port == 0 || port > 65535) {
                return null;
            }
            if (("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443)) {
                port = -1;
            }
            String path = uri.getRawPath();
            if (path == null) {
                path = "";
            }
            while (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            StringBuilder normalized = new StringBuilder(scheme).append("://").append(host.toLowerCase(Locale.ROOT));
            if (port != -1) {
                normalized.append(':').append(port);
            }
            normalized.append(path);
            return normalized.toString();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
