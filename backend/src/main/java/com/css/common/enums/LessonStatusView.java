package com.css.common.enums;

/**
 * 课次展示状态（含派生展示码 PAUSED_PENDING「暂停待排」，不落库）。
 * status=PENDING 且 pausedPending=true 时展示为「暂停待排」，否则展示为 LessonStatus 中文。
 */
public final class LessonStatusView {

    /** 派生展示码：暂停待排 = status=PENDING && pausedPending=true。 */
    public static final String PAUSED_PENDING = "PAUSED_PENDING";

    /** 派生展示码中文标签。 */
    public static final String PAUSED_PENDING_LABEL = "暂停待排";

    private LessonStatusView() {
    }

    /** 展示标签：暂停待排优先（含直接传入派生码 PAUSED_PENDING），否则取课次状态中文。 */
    public static String labelOf(String status, boolean pausedPending) {
        if (PAUSED_PENDING.equals(status) || (pausedPending && LessonStatus.PENDING.getCode().equals(status))) {
            return PAUSED_PENDING_LABEL;
        }
        return LessonStatus.labelOf(status);
    }

    /** 展示码：暂停待排优先，否则返回原状态 code。 */
    public static String codeOf(String status, boolean pausedPending) {
        if (pausedPending && LessonStatus.PENDING.getCode().equals(status)) {
            return PAUSED_PENDING;
        }
        return status;
    }
}
