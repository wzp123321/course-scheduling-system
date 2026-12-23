package com.css.agent.action;

import com.css.agent.policy.AgentArea;

import java.util.LinkedHashSet;
import java.util.Set;

/** 首版可执行动作与高风险引导动作全集（design-detail 5.2 / 4.3）。 */
public enum ActionKind {

    STUDENT_CREATE(ActionMode.EXECUTABLE, "新建学生档案", AgentArea.ADMIN),
    STUDENT_UPDATE(ActionMode.EXECUTABLE, "编辑学生档案", AgentArea.ADMIN),
    SLOT_CREATE(ActionMode.EXECUTABLE, "新增时段", AgentArea.ADMIN),
    SLOT_UPDATE(ActionMode.EXECUTABLE, "编辑时段", AgentArea.ADMIN),
    SLOT_DELETE(ActionMode.EXECUTABLE, "删除时段", AgentArea.ADMIN),
    SLOT_SORT(ActionMode.EXECUTABLE, "调整时段顺序", AgentArea.ADMIN),
    SCHEDULE_SAVE(ActionMode.EXECUTABLE, "保存排课变更", AgentArea.ADMIN),
    LESSON_COMPLETE(ActionMode.EXECUTABLE, "完成课次", AgentArea.WORKBENCH),
    LESSON_PARTIAL(ActionMode.EXECUTABLE, "部分上课", AgentArea.WORKBENCH),
    LESSON_LEAVE(ActionMode.EXECUTABLE, "课次请假", AgentArea.WORKBENCH),
    LESSON_CORRECT(ActionMode.EXECUTABLE, "课次纠错", AgentArea.ADMIN),
    LESSON_NOTE_CREATE(ActionMode.EXECUTABLE, "新增课后记录", AgentArea.ADMIN, AgentArea.WORKBENCH),
    LESSON_NOTE_UPDATE(ActionMode.EXECUTABLE, "修改课后记录", AgentArea.ADMIN, AgentArea.WORKBENCH),
    BILL_MARK_PAID(ActionMode.EXECUTABLE, "标记收费单已收", AgentArea.ADMIN),

    STUDENT_PRICE_UPDATE(ActionMode.GUIDED, "修改学生收费标准", AgentArea.ADMIN),
    STUDENT_PAUSE(ActionMode.GUIDED, "暂停学生", AgentArea.ADMIN),
    STUDENT_RESUME(ActionMode.GUIDED, "恢复学生", AgentArea.ADMIN),
    STUDENT_CLOSE(ActionMode.GUIDED, "学生结课", AgentArea.ADMIN),
    STUDENT_WITHDRAW(ActionMode.GUIDED, "学生退课", AgentArea.ADMIN),
    STUDENT_REOPEN(ActionMode.GUIDED, "学生复课", AgentArea.ADMIN),
    BILL_REVOKE_PAID(ActionMode.GUIDED, "撤销收费单已收", AgentArea.ADMIN),
    REFUND_MARK_REFUNDED(ActionMode.GUIDED, "标记退费已退", AgentArea.ADMIN),
    REFUND_PENDING_MARK_TRANSFERRED(ActionMode.GUIDED, "标记未挂账退款已转账", AgentArea.ADMIN),
    BATCH_BILLS(ActionMode.GUIDED, "批量处理收费单", AgentArea.ADMIN),
    BATCH_STUDENTS(ActionMode.GUIDED, "批量处理学生状态", AgentArea.ADMIN),
    AREA_REDIRECT(ActionMode.GUIDED, "打开目标页面", AgentArea.ADMIN, AgentArea.WORKBENCH);

    private final ActionMode mode;
    private final String title;
    private final Set<AgentArea> areas;

    ActionKind(ActionMode mode, String title, AgentArea... areas) {
        this.mode = mode;
        this.title = title;
        this.areas = Set.of(areas);
    }

    public String code() {
        return name();
    }

    public ActionMode mode() {
        return mode;
    }

    public String title() {
        return title;
    }

    public Set<AgentArea> areas() {
        return areas;
    }

    public boolean executable() {
        return mode == ActionMode.EXECUTABLE;
    }

    public static ActionKind from(String code) {
        if (code == null) {
            return null;
        }
        try {
            return valueOf(code);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static Set<ActionKind> executableKinds() {
        Set<ActionKind> set = new LinkedHashSet<>();
        for (ActionKind kind : values()) {
            if (kind.executable()) {
                set.add(kind);
            }
        }
        return set;
    }
}
