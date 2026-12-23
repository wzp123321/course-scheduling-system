package com.css.agent.policy;

/**
 * 助手区域：管理后台（admin）与工作台（workbench）。
 * <p>区域只由服务端按请求/会话确定，不能由模型参数改变。</p>
 */
public enum AgentArea {

    ADMIN("admin", "管理后台"),
    WORKBENCH("workbench", "工作台");

    private final String code;
    private final String label;

    AgentArea(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static AgentArea fromCode(String code) {
        if (code != null) {
            for (AgentArea area : values()) {
                if (area.code.equals(code)) {
                    return area;
                }
            }
        }
        return null;
    }
}
