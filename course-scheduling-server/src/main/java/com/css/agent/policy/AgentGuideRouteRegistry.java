package com.css.agent.policy;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 引导路由注册表（design-detail 6.5）：只生成服务器白名单内的站内 path 与 query，不接受模型给出的 URL。
 */
@Component
public class AgentGuideRouteRegistry {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 页面上下文 routeName 白名单（Vue Router 的 route.name，已核对 src/router/routes.ts）。 */
    private static final Map<AgentArea, Set<String>> ROUTE_NAMES = Map.of(
            AgentArea.ADMIN, Set.of("admin-dashboard", "admin-students", "admin-schedule", "admin-lessons",
                    "admin-slots", "admin-bills", "admin-refunds", "admin-subjects"),
            AgentArea.WORKBENCH, Set.of("workbench-home"));

    /** 参数校验顺序（固定，方便稳定输出）。 */
    private static final List<String> PARAM_ORDER = List.of("studentId", "lessonId", "subjectId",
            "billId", "refundId", "refundPendingId", "month", "date");

    /** 各 intent 的默认中文标签（引导按钮文案）。 */
    private static final Map<GuideIntent, String> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put(GuideIntent.STUDENT_CREATE, "去管理后台新建学生");
        LABELS.put(GuideIntent.STUDENT_EDIT, "去管理后台编辑学生档案");
        LABELS.put(GuideIntent.STUDENT_PRICE_UPDATE, "去管理后台修改收费标准");
        LABELS.put(GuideIntent.STUDENT_PAUSE, "去管理后台暂停学生");
        LABELS.put(GuideIntent.STUDENT_RESUME, "去管理后台恢复学生");
        LABELS.put(GuideIntent.STUDENT_CLOSE, "去管理后台结课");
        LABELS.put(GuideIntent.STUDENT_WITHDRAW, "去管理后台退课");
        LABELS.put(GuideIntent.STUDENT_REOPEN, "去管理后台复课");
        LABELS.put(GuideIntent.SCHEDULE_EDIT, "去管理后台排课");
        LABELS.put(GuideIntent.SLOT_MANAGE, "去管理后台管理时段");
        LABELS.put(GuideIntent.LESSON_CORRECT, "去管理后台纠错");
        LABELS.put(GuideIntent.LESSON_NOTE, "去管理后台填写课后记录");
        LABELS.put(GuideIntent.BILLING, "去管理后台查看收费单");
        LABELS.put(GuideIntent.BILL_MARK_PAID, "去管理后台处理收款");
        LABELS.put(GuideIntent.BILL_REVOKE_PAID, "去管理后台撤销收款");
        LABELS.put(GuideIntent.REFUND_LIST, "去管理后台查看退费");
        LABELS.put(GuideIntent.REFUND_MARK_REFUNDED, "去管理后台标记退费已退");
        LABELS.put(GuideIntent.REFUND_PENDING_MARK_TRANSFERRED, "去管理后台标记未挂账退款已转账");
        LABELS.put(GuideIntent.LESSON_DAILY, "去工作台处理今日课次");
    }

    /** 解析 intent 的稳定 code；非法返回 null。 */
    public GuideIntent parseIntent(String code) {
        return GuideIntent.fromCode(code);
    }

    public GuideIntent requireIntent(String code) {
        GuideIntent intent = GuideIntent.fromCode(code);
        if (intent == null) {
            throw new IllegalArgumentException("未知引导意图");
        }
        return intent;
    }

    public String defaultLabel(GuideIntent intent) {
        return LABELS.getOrDefault(intent, "去页面处理");
    }

    /** 当前区域允许的页面 routeName 白名单。 */
    public Set<String> routeNames(AgentArea area) {
        if (area == null) {
            return Set.of();
        }
        return ROUTE_NAMES.getOrDefault(area, Set.of());
    }

    public boolean allowsRoute(AgentArea area, String routeName) {
        return routeName != null && routeNames(area).contains(routeName);
    }

    /** 当前区域是否可以生成指向该 intent 的链接（目标区域必须一致）。 */
    public boolean allowsIntent(AgentArea currentArea, GuideIntent intent) {
        return currentArea != null && intent != null && intent.targetArea() == currentArea;
    }

    /** guide_switch_area 只允许目标区域与当前区域不同。 */
    public boolean allowsSwitch(AgentArea currentArea, GuideIntent intent) {
        return currentArea != null && intent != null && intent.targetArea() != currentArea;
    }

    /**
     * 生成单个引导链接（白名单 query，全部值经服务端转换为字符串）。
     * <p>调用方负责确认 intent 与当前区域/对象的业务归属；这里只做参数白名单与格式校验。</p>
     *
     * @throws IllegalArgumentException 参数缺失、未允许或格式非法
     */
    public Map<String, Object> buildLink(GuideIntent intent, Map<String, ?> params) {
        if (intent == null) {
            throw new IllegalArgumentException("引导意图不能为空");
        }
        Map<String, ?> raw = params == null ? Map.of() : params;
        for (String key : raw.keySet()) {
            if ("intent".equals(key)) {
                continue;
            }
            if (!intent.requiredParams().contains(key) && !intent.optionalParams().contains(key)) {
                throw new IllegalArgumentException("不允许的引导参数: " + key);
            }
        }
        for (String required : intent.requiredParams()) {
            Object value = raw.get(required);
            if (value == null || String.valueOf(value).isBlank()) {
                throw new IllegalArgumentException("缺少引导参数: " + required);
            }
        }
        Map<String, String> query = new LinkedHashMap<>();
        query.put("intent", intent.queryIntentValue());
        List<String> ordered = new ArrayList<>(PARAM_ORDER);
        for (String key : ordered) {
            Object value = raw.get(key);
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value);
            if (text.isBlank()) {
                continue;
            }
            if (!intent.requiredParams().contains(key) && !intent.optionalParams().contains(key)) {
                // 不在本 intent 允许范围的可选参数忽略，不进入 query（防止模型夹带）
                continue;
            }
            validateParam(key, text);
            query.put(key, text);
        }
        // 兜底：确保必填参数已写入 query
        for (String required : intent.requiredParams()) {
            if (!query.containsKey(required)) {
                throw new IllegalArgumentException("缺少引导参数: " + required);
            }
        }

        Map<String, Object> link = new LinkedHashMap<>();
        link.put("targetArea", intent.targetArea().code());
        link.put("intent", intent.code());
        link.put("route", intent.route());
        link.put("query", query);
        String objectType = null;
        Long objectId = null;
        for (String key : PARAM_ORDER) {
            if (query.containsKey(key) && key.endsWith("Id")) {
                ObjectType found = objectTypeFor(key);
                if (found != null) {
                    objectType = found.type;
                    try {
                        objectId = Long.valueOf(query.get(key));
                    } catch (NumberFormatException ignored) {
                        objectId = null;
                    }
                    break;
                }
            }
        }
        link.put("objectType", objectType);
        link.put("objectId", objectId);
        link.put("label", defaultLabel(intent));
        return link;
    }

    /** 批量生成逐对象链接（最多 maxLinks 条）；超出由调用方提示总数与缩小范围。 */
    public List<Map<String, Object>> buildLinks(GuideIntent intent, List<Map<String, ?>> paramsList, int maxLinks) {
        List<Map<String, Object>> links = new ArrayList<>();
        if (paramsList == null || maxLinks <= 0) {
            return links;
        }
        int count = Math.min(paramsList.size(), maxLinks);
        for (int i = 0; i < count; i++) {
            links.add(buildLink(intent, paramsList.get(i)));
        }
        return links;
    }

    private record ObjectType(String type) {
    }

    private static ObjectType objectTypeFor(String key) {
        return switch (key) {
            case "studentId" -> new ObjectType("STUDENT");
            case "lessonId" -> new ObjectType("LESSON");
            case "billId" -> new ObjectType("BILL");
            case "refundId" -> new ObjectType("REFUND");
            case "refundPendingId" -> new ObjectType("REFUND_PENDING");
            default -> null;
        };
    }

    private static void validateParam(String key, String value) {
        if (key.endsWith("Id")) {
            long id;
            try {
                id = Long.parseLong(value);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("引导参数 " + key + " 必须为正整数");
            }
            if (id <= 0) {
                throw new IllegalArgumentException("引导参数 " + key + " 必须为正整数");
            }
        } else if ("month".equals(key)) {
            try {
                YearMonth.parse(value, MONTH);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("引导参数 month 格式非法");
            }
        } else if ("date".equals(key)) {
            try {
                LocalDate.parse(value, DATE);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("引导参数 date 格式非法");
            }
        }
    }

    /** 供测试/文档使用：全部允许的 routeName。 */
    public Set<String> allRouteNames() {
        Set<String> all = new LinkedHashSet<>();
        ROUTE_NAMES.values().forEach(all::addAll);
        return all;
    }
}
