package com.css.common.enums;

import com.css.common.meta.MetaService;
import com.css.common.meta.vo.EnumItemVO;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 枚举与字典单测：每个枚举 code 唯一、label 非空，与 api-contract.md §1.7 枚举表逐项一致。
 */
class MetaEnumsTest {

    private final MetaService metaService = new MetaService();

    @Test
    void dictionaryContainsAllKeysInFixedOrderAndMatchesContract() {
        Map<String, List<EnumItemVO>> dictionary = metaService.dictionary();

        assertEquals(List.of(
                "lessonStatus", "studentStatus", "courseStatus", "billStatus", "billItemType",
                "refundStatus", "refundPendingStatus", "originType", "deductionState", "sourceClient",
                "objectType", "operationAction", "gender", "scheduleChangeType", "scheduleConflictReason",
                "billGenerateAction", "deferredOutcome"), new ArrayList<>(dictionary.keySet()));
        assertEquals(MetaService.DICTIONARY_KEYS, new ArrayList<>(dictionary.keySet()));

        assertItems(dictionary.get("lessonStatus"), List.of(
                Map.entry("PENDING", "待上课"),
                Map.entry("COMPLETED", "已完成"),
                Map.entry("PARTIAL", "部分上课"),
                Map.entry("DEFERRED_PENDING", "顺延待排"),
                Map.entry("DEFERRED_SCHEDULED", "顺延已补"),
                Map.entry("RESCHEDULED", "调课"),
                Map.entry("LEAVE", "请假"),
                Map.entry("CANCELLED", "已作废"),
                Map.entry("PAUSED_PENDING", "暂停待排")));
        assertItems(dictionary.get("studentStatus"), List.of(
                Map.entry("ACTIVE", "在读"),
                Map.entry("PAUSED", "暂停"),
                Map.entry("CLOSED", "结课"),
                Map.entry("WITHDRAWN", "退课")));
        assertItems(dictionary.get("courseStatus"), List.of(
                Map.entry("ACTIVE", "在读"),
                Map.entry("CLOSED", "结课")));
        assertItems(dictionary.get("billStatus"), List.of(
                Map.entry("UNPAID", "未收"),
                Map.entry("PAID", "已收"),
                Map.entry("CANCELLED", "已取消")));
        assertItems(dictionary.get("billItemType"), List.of(
                Map.entry("NORMAL", "正常计费"),
                Map.entry("PRIOR_MONTH", "往月补计")));
        assertItems(dictionary.get("refundStatus"), List.of(
                Map.entry("PENDING_REFUND", "待退"),
                Map.entry("REFUNDED", "已退")));
        assertItems(dictionary.get("refundPendingStatus"), List.of(
                Map.entry("PENDING", "待处理"),
                Map.entry("PROCESSED", "已处理")));
        assertItems(dictionary.get("originType"), List.of(
                Map.entry("NEW", "新增排课"),
                Map.entry("RESCHEDULE", "调课生成"),
                Map.entry("DEFER", "顺延待排"),
                Map.entry("MAKEUP", "顺延补课")));
        assertItems(dictionary.get("deductionState"), List.of(
                Map.entry("PENDING", "待入账"),
                Map.entry("BILLED", "已入账账单"),
                Map.entry("UNBILLED_REFUND", "已转未挂账退款")));
        assertItems(dictionary.get("sourceClient"), List.of(
                Map.entry("web-admin", "Web 管理后台"),
                Map.entry("web-workbench", "Web 工作台"),
                Map.entry("miniapp", "小程序"),
                Map.entry("system", "系统任务")));
        assertItems(dictionary.get("objectType"), List.of(
                Map.entry("LESSON", "课次"),
                Map.entry("BILL", "收费单"),
                Map.entry("REFUND", "退费单"),
                Map.entry("REFUND_PENDING", "未挂账退款"),
                Map.entry("STUDENT", "学生")));
        assertItems(dictionary.get("gender"), List.of(
                Map.entry("MALE", "男"),
                Map.entry("FEMALE", "女"),
                Map.entry("UNKNOWN", "未知")));
        assertItems(dictionary.get("scheduleChangeType"), List.of(
                Map.entry("ADD", "新增排课"),
                Map.entry("MOVE", "调课"),
                Map.entry("REMOVE", "取消排课"),
                Map.entry("UPDATE", "修改课次"),
                Map.entry("DEFER_MAKEUP", "顺延补课")));
        assertItems(dictionary.get("scheduleConflictReason"), List.of(
                Map.entry("CELL_OCCUPIED", "该格已有排课"),
                Map.entry("TIME_OVERLAP", "该学生同日已有时间重叠的课次"),
                Map.entry("TEACHER_TIME_OVERLAP", "教师同日已有时间重叠的课次"),
                Map.entry("STUDENT_NOT_AVAILABLE", "学生非在读或无该学科在读课程"),
                Map.entry("SUBJECT_MISMATCH", "学科与当前排课学科不一致"),
                Map.entry("LESSON_NOT_FOUND", "课次不存在"),
                Map.entry("LESSON_NOT_MOVABLE", "课次当前状态不允许该操作"),
                Map.entry("LESSON_DATE_READONLY", "课次所在日期只读"),
                Map.entry("SLOT_NOT_FOUND", "时段模板不存在"),
                Map.entry("CROSS_MONTH_NOT_ALLOWED", "跨月调课不允许，请走顺延"),
                Map.entry("BILLED_CANNOT_REMOVE", "已计费课次不可取消，请改调课或顺延"),
                Map.entry("BILLED_CANNOT_CHANGE_STUDENT", "已计费课次不可更换学生"),
                Map.entry("DEFERRED_NOT_PENDING", "原记录不是顺延待排"),
                Map.entry("INVALID_CHANGE", "变更字段缺失或非法"),
                Map.entry("DUPLICATE_CHANGE", "同一目标重复提交")));
        assertItems(dictionary.get("billGenerateAction"), List.of(
                Map.entry("CREATED", "新建收费单"),
                Map.entry("UPDATED", "并入重算"),
                Map.entry("REVIVED", "复活重算"),
                Map.entry("SKIPPED_PAID", "已收跳过")));
        assertItems(dictionary.get("deferredOutcome"), List.of(
                Map.entry("PLACED", "本次补课"),
                Map.entry("CONFLICT", "落点冲突未补"),
                Map.entry("NOT_PLACED", "本次未排入")));

        assertOperationActions(dictionary.get("operationAction"), List.of(
                new String[]{"LESSON_CREATE", "新增排课", "LESSON"},
                new String[]{"LESSON_RESCHEDULE", "调课（原课次留痕）", "LESSON"},
                new String[]{"LESSON_COMPLETE", "完成", "LESSON"},
                new String[]{"LESSON_PARTIAL", "部分上课", "LESSON"},
                new String[]{"LESSON_LEAVE", "请假", "LESSON"},
                new String[]{"LESSON_CORRECT_TO_LEAVE", "纠错改判请假", "LESSON"},
                new String[]{"LESSON_CORRECT_TO_COMPLETED", "纠错改判已完成", "LESSON"},
                new String[]{"LESSON_CORRECT_TO_PARTIAL", "纠错改判部分上课", "LESSON"},
                new String[]{"LESSON_CORRECT_CANCEL_DEFER", "纠错撤销顺延待排", "LESSON"},
                new String[]{"LESSON_DEFER", "顺延（原课次作废留痕）", "LESSON"},
                new String[]{"LESSON_DEFER_PENDING", "生成顺延待排", "LESSON"},
                new String[]{"LESSON_MAKEUP_ARCHIVE", "顺延补课归档（原待排转顺延已补）", "LESSON"},
                new String[]{"LESSON_MAKEUP_APPLY", "顺延补课（新建顺延课次）", "LESSON"},
                new String[]{"LESSON_PAUSE_PENDING", "暂停待排", "LESSON"},
                new String[]{"LESSON_PAUSE_RESUME", "暂停恢复转顺延待排", "LESSON"},
                new String[]{"LESSON_CANCEL", "取消排课", "LESSON"},
                new String[]{"LESSON_WITHDRAW_CANCEL", "退课作废", "LESSON"},
                new String[]{"BILL_GENERATE", "生成收费单", "BILL"},
                new String[]{"BILL_RECALCULATE", "并入重算", "BILL"},
                new String[]{"BILL_REVIVE", "复活重算（已取消恢复未收）", "BILL"},
                new String[]{"BILL_MARK_PAID", "标记已收", "BILL"},
                new String[]{"BILL_REVOKE_PAID", "撤销收款", "BILL"},
                new String[]{"BILL_CANCEL", "退课取消", "BILL"},
                new String[]{"BILL_WITHDRAW_RECALC", "退课重算", "BILL"},
                new String[]{"REFUND_GENERATE", "生成退费单", "REFUND"},
                new String[]{"REFUND_MARK_REFUNDED", "标记已退", "REFUND"},
                new String[]{"REFUND_PENDING_GENERATE", "生成未挂账退款", "REFUND_PENDING"},
                new String[]{"REFUND_PENDING_PROCESS", "标记已转账", "REFUND_PENDING"},
                new String[]{"STUDENT_CLOSE", "结课", "STUDENT"},
                new String[]{"STUDENT_PAUSE", "暂停", "STUDENT"},
                new String[]{"STUDENT_RESUME", "恢复", "STUDENT"},
                new String[]{"STUDENT_WITHDRAW", "退课", "STUDENT"},
                new String[]{"STUDENT_REOPEN", "复课", "STUDENT"},
                new String[]{"STUDENT_PRICE_UPDATE", "改单价", "STUDENT"}));
    }

    @Test
    void lessonStatusDerivedPausedPendingIsMarkedDerivedOnly() {
        List<EnumItemVO> lessonStatus = metaService.lessonStatusItems();
        EnumItemVO pausedPending = lessonStatus.get(lessonStatus.size() - 1);
        assertEquals("PAUSED_PENDING", pausedPending.code());
        assertEquals("暂停待排", pausedPending.label());
        assertEquals(Boolean.TRUE, pausedPending.derived());
        assertNull(pausedPending.objectType());

        for (int i = 0; i < lessonStatus.size() - 1; i++) {
            assertNull(lessonStatus.get(i).derived(), "落库状态不应带 derived: " + lessonStatus.get(i).code());
        }
        // 暂停待排不是落库状态
        assertThrows(BizException.class, () -> LessonStatus.of("PAUSED_PENDING"));
    }

    @Test
    void operationActionItemsCarryObjectTypeAndNoDerived() {
        for (EnumItemVO item : metaService.actionItems()) {
            assertNotNull(item.objectType(), "operationAction 项必须带 objectType: " + item.code());
            assertNull(item.derived());
        }
    }

    @Test
    void everyEnumCodeIsUniqueAndLabelIsNotBlank() {
        CodeEnum[][] all = {
                LessonStatus.values(), LessonOriginType.values(), DeductionState.values(),
                StudentStatus.values(), CourseStatus.values(), Gender.values(),
                BillStatus.values(), BillItemType.values(), RefundStatus.values(), RefundPendingStatus.values(),
                SourceClient.values(), OperationObjectType.values(), OperationAction.values(),
                ScheduleChangeType.values(), ScheduleConflictReason.values(), BillGenerateAction.values(),
                DeferredOutcome.values()
        };
        for (CodeEnum[] values : all) {
            assertTrue(values.length > 0, "枚举不能为空");
            Set<String> codes = new HashSet<>();
            for (CodeEnum value : values) {
                assertNotNull(value.getCode(), "code 不能为空");
                assertFalse(value.getCode().isBlank(), "code 不能为空白");
                assertNotNull(value.getLabel(), "label 不能为空: " + value.getCode());
                assertFalse(value.getLabel().isBlank(), "label 不能为空白: " + value.getCode());
                assertTrue(codes.add(value.getCode()), "code 重复: " + value.getCode());
            }
        }
    }

    @Test
    void dictionaryItemsHaveUniqueCodesPerKey() {
        for (Map.Entry<String, List<EnumItemVO>> entry : metaService.dictionary().entrySet()) {
            Set<String> codes = new HashSet<>();
            for (EnumItemVO item : entry.getValue()) {
                assertTrue(codes.add(item.code()), entry.getKey() + " 存在重复 code: " + item.code());
                assertNotNull(item.label());
                assertFalse(item.label().isBlank());
            }
        }
    }

    @Test
    void ofRejectsIllegalCodeWith40001() {
        List<BizException> exceptions = new ArrayList<>();
        exceptions.add(assertThrows(BizException.class, () -> LessonStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> StudentStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> CourseStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> BillStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> BillItemType.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> RefundStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> RefundPendingStatus.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> LessonOriginType.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> DeductionState.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> SourceClient.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> OperationObjectType.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> OperationAction.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> Gender.of("NOT_A_GENDER")));
        exceptions.add(assertThrows(BizException.class, () -> ScheduleChangeType.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> ScheduleConflictReason.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> BillGenerateAction.of("UNKNOWN")));
        exceptions.add(assertThrows(BizException.class, () -> DeferredOutcome.of("UNKNOWN")));
        for (BizException ex : exceptions) {
            assertEquals(ErrorCode.PARAM_INVALID, ex.getErrorCode());
        }
        // 请求头不接受 system（仅服务端内部使用）
        BizException headerEx = assertThrows(BizException.class, () -> SourceClient.ofHeader("system"));
        assertEquals(ErrorCode.SOURCE_CLIENT_INVALID, headerEx.getErrorCode());
        assertEquals(SourceClient.WEB_ADMIN, SourceClient.ofHeader("web-admin"));
        assertEquals(SourceClient.WEB_WORKBENCH, SourceClient.ofHeader("web-workbench"));
        assertEquals(SourceClient.MINIAPP, SourceClient.ofHeader("miniapp"));
    }

    @Test
    void labelOfFallsBackToCodeOrNull() {
        assertEquals("待上课", LessonStatus.labelOf("PENDING"));
        assertEquals("PENDING_X", LessonStatus.labelOf("PENDING_X"));
        assertNull(LessonStatus.labelOf(null));
        assertNull(DeductionState.labelOf(null));
        assertEquals("已入账账单", DeductionState.labelOf("BILLED"));
        assertEquals("完成", OperationAction.labelOf("LESSON_COMPLETE"));
        assertEquals("LESSON", OperationAction.objectTypeOf("LESSON_COMPLETE"));
        assertEquals("REFUND_PENDING", OperationAction.objectTypeOf("REFUND_PENDING_PROCESS"));
        assertNull(OperationAction.objectTypeOf("NOT_EXISTS"));
    }

    @Test
    void lessonStatusViewDerivesPausedPendingLabel() {
        assertEquals("暂停待排", LessonStatusView.labelOf("PENDING", true));
        assertEquals("待上课", LessonStatusView.labelOf("PENDING", false));
        assertEquals("已完成", LessonStatusView.labelOf("COMPLETED", true));
        assertEquals("已完成", LessonStatusView.labelOf("COMPLETED", false));
        assertEquals("暂停待排", LessonStatusView.labelOf(LessonStatusView.PAUSED_PENDING, false));
        assertEquals("PAUSED_PENDING", LessonStatusView.codeOf("PENDING", true));
        assertEquals("PENDING", LessonStatusView.codeOf("PENDING", false));
        assertEquals("COMPLETED", LessonStatusView.codeOf("COMPLETED", true));
    }

    private static void assertItems(List<EnumItemVO> actual, List<Map.Entry<String, String>> expected) {
        assertNotNull(actual);
        assertEquals(expected.size(), actual.size());
        Map<String, String> actualMap = new LinkedHashMap<>();
        for (int i = 0; i < expected.size(); i++) {
            EnumItemVO item = actual.get(i);
            assertEquals(expected.get(i).getKey(), item.code(), "第 " + i + " 项 code 不一致");
            assertEquals(expected.get(i).getValue(), item.label(), "code=" + item.code() + " 的 label 不一致");
            if ("PAUSED_PENDING".equals(item.code())) {
                assertEquals(Boolean.TRUE, item.derived(), "PAUSED_PENDING 必须带 derived:true");
            } else {
                assertNull(item.derived(), "落库枚举项不应带 derived: " + item.code());
            }
            assertNull(item.objectType(), "普通枚举项不应带 objectType: " + item.code());
            actualMap.put(item.code(), item.label());
        }
        assertEquals(expected.size(), actualMap.size());
    }

    private static void assertOperationActions(List<EnumItemVO> actual, List<String[]> expected) {
        assertNotNull(actual);
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            EnumItemVO item = actual.get(i);
            assertEquals(expected.get(i)[0], item.code(), "第 " + i + " 项 action code 不一致");
            assertEquals(expected.get(i)[1], item.label(), "action=" + item.code() + " 的 label 不一致");
            assertEquals(expected.get(i)[2], item.objectType(), "action=" + item.code() + " 的 objectType 不一致");
            assertNull(item.derived());
        }
    }
}
