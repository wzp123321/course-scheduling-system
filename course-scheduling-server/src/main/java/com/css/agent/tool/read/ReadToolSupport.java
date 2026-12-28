package com.css.agent.tool.read;

import com.css.agent.policy.AgentDataEgressPolicy;
import com.css.agent.tool.ToolOutcome;
import com.css.billing.vo.BillDeductionVO;
import com.css.billing.vo.BillItemVO;
import com.css.billing.vo.RefundItemVO;
import com.css.billing.vo.RefundPendingVO;
import com.css.common.log.vo.OperationLogVO;
import com.css.lesson.vo.LessonDetailVO;
import com.css.lesson.vo.LessonListItemVO;
import com.css.slot.vo.SlotVO;
import com.css.student.vo.StudentPriceVO;
import com.css.workbench.vo.WorkbenchLessonVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 只读工具公共支撑：字段级白名单映射、日期格式、参数读取与统一结果包装。
 * 普通查询映射绝不包含电话/地址/备注/课后记录正文。
 */
abstract class ReadToolSupport {

    protected static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    protected static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    protected static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    protected final ObjectMapper objectMapper;
    protected final AgentDataEgressPolicy egressPolicy;

    protected ReadToolSupport(ObjectMapper objectMapper, AgentDataEgressPolicy egressPolicy) {
        this.objectMapper = objectMapper;
        this.egressPolicy = egressPolicy;
    }

    // ------------------------------------------------------------------ JSON helpers

    protected static ObjectNode obj() {
        return JsonNodeFactory.instance.objectNode();
    }

    protected static ArrayNode arr() {
        return JsonNodeFactory.instance.arrayNode();
    }

    protected static String date(LocalDate value) {
        return value == null ? null : DATE_FMT.format(value);
    }

    protected static String dateTime(LocalDateTime value) {
        return value == null ? null : DATETIME_FMT.format(value);
    }

    protected static String time(LocalTime value) {
        return value == null ? null : TIME_FMT.format(value);
    }

    protected static String month(YearMonth value) {
        return value == null ? null : value.format(DateTimeFormatter.ofPattern("yyyy-MM"));
    }

    protected static String textArg(JsonNode args, String name) {
        JsonNode node = args == null ? null : args.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText();
        return text.isBlank() ? null : text.trim();
    }

    protected static Long longArg(JsonNode args, String name) {
        JsonNode node = args == null ? null : args.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asLong();
    }

    protected static int intArg(JsonNode args, String name, int defaultValue) {
        JsonNode node = args == null ? null : args.get(name);
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        return node.asInt();
    }

    protected static boolean boolArg(JsonNode args, String name, boolean defaultValue) {
        JsonNode node = args == null ? null : args.get(name);
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        return node.asBoolean(defaultValue);
    }

    protected static YearMonth requireMonth(String text, String field) {
        if (text == null) {
            return null;
        }
        try {
            return YearMonth.parse(text);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(field + " 必须为 YYYY-MM");
        }
    }

    protected static LocalDate requireDate(String text, String field) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(field + " 必须为 YYYY-MM-DD");
        }
    }

    protected static ObjectNode put(ObjectNode target, String key, Object value) {
        if (value == null) {
            target.putNull(key);
        } else if (value instanceof Integer i) {
            target.put(key, i);
        } else if (value instanceof Long l) {
            target.put(key, l);
        } else if (value instanceof Boolean b) {
            target.put(key, b);
        } else {
            target.put(key, String.valueOf(value));
        }
        return target;
    }

    /** 列表结果包装：统一 list/total/page/size，并在空列表时给出明确的 notice。 */
    protected ToolOutcome listOutcome(ObjectNode data, ArrayNode list, long total, int page, int size,
                                      String emptyNotice) {
        data.set("list", list);
        data.put("total", total);
        data.put("page", page);
        data.put("size", size);
        ToolOutcome outcome = ToolOutcome.success(data).withTotal(total);
        if (list.isEmpty() && emptyNotice != null) {
            outcome = outcome.withNotice(emptyNotice);
        }
        return outcome;
    }

    // ------------------------------------------------------------------ safe mappers

    protected ObjectNode price(StudentPriceVO v) {
        ObjectNode n = obj();
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("unitPrice", v.unitPrice());
        return n;
    }

    /** 只读工具结果只映射白名单字段（无 remark，无操作记录原文）。 */
    protected ObjectNode safeOperationLog(OperationLogVO v, boolean includeRemark) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("objectType", v.objectType());
        n.put("objectTypeLabel", v.objectTypeLabel());
        n.put("objectId", v.objectId());
        n.put("action", v.action());
        n.put("actionLabel", v.actionLabel());
        n.put("fromStatus", v.fromStatus());
        n.put("fromStatusLabel", v.fromStatusLabel());
        n.put("toStatus", v.toStatus());
        n.put("toStatusLabel", v.toStatusLabel());
        n.put("sourceClient", v.sourceClient());
        n.put("sourceClientLabel", v.sourceClientLabel());
        n.put("createdAt", dateTime(v.createdAt()));
        if (includeRemark) {
            String remark = v.remark();
            n.put("remark", remark == null || remark.isBlank() ? "" : egressPolicy.snippet(remark, 200));
        }
        return n;
    }

    protected ObjectNode slot(SlotVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("name", v.name());
        n.put("startTime", time(v.startTime()));
        n.put("endTime", time(v.endTime()));
        n.put("plannedMinutes", v.plannedMinutes());
        n.put("sortOrder", v.sortOrder());
        return n;
    }

    protected ObjectNode workbenchLesson(WorkbenchLessonVO v) {
        ObjectNode n = obj();
        n.put("lessonId", v.lessonId());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("lessonDate", date(v.lessonDate()));
        n.put("slotName", v.slotName());
        n.put("slotStart", time(v.slotStart()));
        n.put("slotEnd", time(v.slotEnd()));
        n.put("plannedMinutes", v.plannedMinutes());
        n.put("actualMinutes", v.actualMinutes());
        n.put("shortMinutes", v.shortMinutes());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("pausedPending", v.pausedPending());
        n.put("isMakeup", v.isMakeup());
        n.put("billId", v.billId());
        n.put("operable", v.operable());
        return n;
    }

    protected ObjectNode lessonListItem(LessonListItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("courseId", v.courseId());
        n.put("lessonDate", date(v.lessonDate()));
        n.put("slotId", v.slotId());
        n.put("slotName", v.slotName());
        n.put("slotStart", time(v.slotStart()));
        n.put("slotEnd", time(v.slotEnd()));
        n.put("plannedMinutes", v.plannedMinutes());
        n.put("actualMinutes", v.actualMinutes());
        n.put("shortMinutes", v.shortMinutes());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("pausedPending", v.pausedPending());
        n.put("originType", v.originType());
        n.put("originTypeLabel", v.originTypeLabel());
        n.put("isMakeup", v.isMakeup());
        n.put("originLessonId", v.originLessonId());
        n.put("originLessonDate", date(v.originLessonDate()));
        n.put("deferredFromDate", date(v.deferredFromDate()));
        n.put("billId", v.billId());
        n.put("billMonth", v.billMonth());
        n.put("deductionState", v.deductionState());
        n.put("deductionStateLabel", v.deductionStateLabel());
        n.put("deductionAmount", v.deductionAmount());
        n.put("hasNote", v.hasNote());
        n.put("createdAt", dateTime(v.createdAt()));
        n.put("updatedAt", dateTime(v.updatedAt()));
        return n;
    }

    protected ObjectNode lessonDetail(LessonDetailVO v, boolean operable) {
        LessonListItemVO item = new LessonListItemVO(v.id(), v.studentId(), v.studentName(), v.subjectId(),
                v.subjectName(), v.courseId(), v.lessonDate(), v.slotId(), v.slotName(), v.slotStart(), v.slotEnd(),
                v.plannedMinutes(), v.actualMinutes(), v.shortMinutes(), v.status(), v.statusLabel(),
                v.pausedPending(), v.originType(), v.originTypeLabel(), v.isMakeup(), v.originLessonId(),
                v.originLessonDate(), v.deferredFromDate(), v.billId(), v.billMonth(), v.deductionState(), v.deductionStateLabel(),
                v.deductionAmount(), v.remark(), v.hasNote(), v.createdAt(), v.updatedAt());
        ObjectNode n = lessonListItem(item);
        n.put("operable", operable);
        return n;
    }

    protected ObjectNode refundPending(RefundPendingVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("studentId", v.studentId());
        n.put("studentName", v.studentName());
        n.put("sourceLessonId", v.sourceLessonId());
        n.put("sourceMonth", v.sourceMonth());
        n.put("sourceLessonDate", date(v.sourceLessonDate()));
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("shortMinutes", v.shortMinutes());
        n.put("plannedMinutes", v.plannedMinutes());
        n.put("amount", v.amount());
        n.put("status", v.status());
        n.put("statusLabel", v.statusLabel());
        n.put("processedAt", dateTime(v.processedAt()));
        n.put("createdAt", dateTime(v.createdAt()));
        return n;
    }

    protected ObjectNode billItem(BillItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("itemType", v.itemType());
        n.put("itemTypeLabel", v.itemTypeLabel());
        n.put("sourceMonth", v.sourceMonth());
        n.put("lessonCount", v.lessonCount());
        n.put("unitPrice", v.unitPrice());
        n.put("subtotal", v.subtotal());
        return n;
    }

    protected ObjectNode billDeduction(BillDeductionVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("lessonId", v.lessonId());
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("sourceMonth", v.sourceMonth());
        n.put("sourceLessonDate", date(v.sourceLessonDate()));
        n.put("shortMinutes", v.shortMinutes());
        n.put("plannedMinutes", v.plannedMinutes());
        n.put("deductionAmount", v.deductionAmount());
        return n;
    }

    protected ObjectNode refundItem(RefundItemVO v) {
        ObjectNode n = obj();
        n.put("id", v.id());
        n.put("subjectId", v.subjectId());
        n.put("subjectName", v.subjectName());
        n.put("lessonCount", v.lessonCount());
        n.put("unitPrice", v.unitPrice());
        n.put("subtotal", v.subtotal());
        return n;
    }

    protected ArrayNode billItems(List<BillItemVO> items) {
        ArrayNode array = arr();
        if (items != null) {
            for (BillItemVO item : items) {
                array.add(billItem(item));
            }
        }
        return array;
    }

    protected ArrayNode billDeductions(List<BillDeductionVO> deductions) {
        ArrayNode array = arr();
        if (deductions != null) {
            for (BillDeductionVO item : deductions) {
                array.add(billDeduction(item));
            }
        }
        return array;
    }

    protected ArrayNode refundItems(List<RefundItemVO> items) {
        ArrayNode array = arr();
        if (items != null) {
            for (RefundItemVO item : items) {
                array.add(refundItem(item));
            }
        }
        return array;
    }

    protected ArrayNode safeOperationLogs(List<OperationLogVO> logs, boolean includeRemark) {
        ArrayNode array = arr();
        if (logs != null) {
            for (OperationLogVO log : logs) {
                array.add(safeOperationLog(log, includeRemark));
            }
        }
        return array;
    }
}
