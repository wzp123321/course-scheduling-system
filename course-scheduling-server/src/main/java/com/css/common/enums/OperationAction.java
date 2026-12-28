package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 操作动作（落库 operation_log.action），每个动作归属一个 {@link OperationObjectType}。
 * 清单与 from→to 见 api-contract.md §1.7.12。
 */
public enum OperationAction implements CodeEnum {

    // ---- LESSON 课次 ----
    LESSON_CREATE("新增排课", OperationObjectType.LESSON),
    LESSON_RESCHEDULE("调课（原课次留痕）", OperationObjectType.LESSON),
    LESSON_COMPLETE("完成", OperationObjectType.LESSON),
    LESSON_PARTIAL("部分上课", OperationObjectType.LESSON),
    LESSON_LEAVE("请假", OperationObjectType.LESSON),
    LESSON_CORRECT_TO_LEAVE("纠错改判请假", OperationObjectType.LESSON),
    LESSON_CORRECT_TO_COMPLETED("纠错改判已完成", OperationObjectType.LESSON),
    LESSON_CORRECT_TO_PARTIAL("纠错改判部分上课", OperationObjectType.LESSON),
    LESSON_CORRECT_CANCEL_DEFER("纠错撤销顺延待排", OperationObjectType.LESSON),
    LESSON_DEFER("顺延（原课次作废留痕）", OperationObjectType.LESSON),
    LESSON_DEFER_PENDING("生成顺延待排", OperationObjectType.LESSON),
    LESSON_MAKEUP_ARCHIVE("顺延补课归档（原待排转顺延已补）", OperationObjectType.LESSON),
    LESSON_MAKEUP_APPLY("顺延补课（新建顺延课次）", OperationObjectType.LESSON),
    LESSON_PAUSE_PENDING("暂停待排", OperationObjectType.LESSON),
    LESSON_PAUSE_RESUME("暂停恢复转顺延待排", OperationObjectType.LESSON),
    LESSON_CANCEL("取消排课", OperationObjectType.LESSON),
    LESSON_WITHDRAW_CANCEL("退课作废", OperationObjectType.LESSON),

    // ---- BILL 收费单 ----
    BILL_GENERATE("生成收费单", OperationObjectType.BILL),
    BILL_RECALCULATE("并入重算", OperationObjectType.BILL),
    BILL_REVIVE("复活重算（已取消恢复未收）", OperationObjectType.BILL),
    BILL_MARK_PAID("标记已收", OperationObjectType.BILL),
    BILL_REVOKE_PAID("撤销收款", OperationObjectType.BILL),
    BILL_CANCEL("退课取消", OperationObjectType.BILL),
    BILL_WITHDRAW_RECALC("退课重算", OperationObjectType.BILL),

    // ---- REFUND 退费单 ----
    REFUND_GENERATE("生成退费单", OperationObjectType.REFUND),
    REFUND_MARK_REFUNDED("标记已退", OperationObjectType.REFUND),

    // ---- REFUND_PENDING 未挂账退款 ----
    REFUND_PENDING_GENERATE("生成未挂账退款", OperationObjectType.REFUND_PENDING),
    REFUND_PENDING_PROCESS("标记已转账", OperationObjectType.REFUND_PENDING),

    // ---- STUDENT 学生 ----
    STUDENT_CLOSE("结课", OperationObjectType.STUDENT),
    STUDENT_PAUSE("暂停", OperationObjectType.STUDENT),
    STUDENT_RESUME("恢复", OperationObjectType.STUDENT),
    STUDENT_WITHDRAW("退课", OperationObjectType.STUDENT),
    STUDENT_REOPEN("复课", OperationObjectType.STUDENT),
    STUDENT_PRICE_UPDATE("改单价", OperationObjectType.STUDENT);

    private final String code;
    private final String label;
    private final OperationObjectType objectType;

    OperationAction(String label, OperationObjectType objectType) {
        this.code = name();
        this.label = label;
        this.objectType = objectType;
    }

    @Override
    public String getCode() {
        return code;
    }

    @Override
    public String getLabel() {
        return label;
    }

    public OperationObjectType getObjectType() {
        return objectType;
    }

    public static OperationAction of(String code) {
        if (code != null) {
            for (OperationAction value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的操作动作: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (OperationAction value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }

    /** 动作所属对象类型 code；找不到返回 null。 */
    public static String objectTypeOf(String code) {
        if (code != null) {
            for (OperationAction value : values()) {
                if (value.code.equals(code)) {
                    return value.objectType.getCode();
                }
            }
        }
        return null;
    }
}
