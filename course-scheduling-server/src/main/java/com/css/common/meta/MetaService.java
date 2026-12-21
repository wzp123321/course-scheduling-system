package com.css.common.meta;

import com.css.common.enums.BillGenerateAction;
import com.css.common.enums.BillItemType;
import com.css.common.enums.BillStatus;
import com.css.common.enums.CodeEnum;
import com.css.common.enums.CourseStatus;
import com.css.common.enums.DeductionState;
import com.css.common.enums.DeferredOutcome;
import com.css.common.enums.Gender;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.LessonStatusView;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.RefundPendingStatus;
import com.css.common.enums.RefundStatus;
import com.css.common.enums.ScheduleChangeType;
import com.css.common.enums.ScheduleConflictReason;
import com.css.common.enums.SourceClient;
import com.css.common.enums.StudentStatus;
import com.css.common.meta.vo.EnumItemVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 组装枚举字典（GET /api/meta/enums）：键顺序固定，含派生 PAUSED_PENDING 与 operationAction.objectType。
 */
@Service
public class MetaService {

    /** 字典键固定顺序（api-contract.md §3.1）。 */
    public static final List<String> DICTIONARY_KEYS = List.of(
            "lessonStatus", "studentStatus", "courseStatus", "billStatus", "billItemType",
            "refundStatus", "refundPendingStatus", "originType", "deductionState", "sourceClient",
            "objectType", "operationAction", "gender", "scheduleChangeType", "scheduleConflictReason",
            "billGenerateAction", "deferredOutcome");

    /** 返回全部枚举字典（LinkedHashMap，键顺序固定）。 */
    public Map<String, List<EnumItemVO>> dictionary() {
        Map<String, List<EnumItemVO>> map = new LinkedHashMap<>();
        map.put("lessonStatus", lessonStatusItems());
        map.put("studentStatus", items(StudentStatus.values()));
        map.put("courseStatus", items(CourseStatus.values()));
        map.put("billStatus", items(BillStatus.values()));
        map.put("billItemType", items(BillItemType.values()));
        map.put("refundStatus", items(RefundStatus.values()));
        map.put("refundPendingStatus", items(RefundPendingStatus.values()));
        map.put("originType", items(LessonOriginType.values()));
        map.put("deductionState", items(DeductionState.values()));
        map.put("sourceClient", items(SourceClient.values()));
        map.put("objectType", items(OperationObjectType.values()));
        map.put("operationAction", actionItems());
        map.put("gender", items(Gender.values()));
        map.put("scheduleChangeType", items(ScheduleChangeType.values()));
        map.put("scheduleConflictReason", items(ScheduleConflictReason.values()));
        map.put("billGenerateAction", items(BillGenerateAction.values()));
        map.put("deferredOutcome", items(DeferredOutcome.values()));
        return Collections.unmodifiableMap(map);
    }

    /** 普通枚举项列表（{code,label}）。 */
    public List<EnumItemVO> items(CodeEnum[] values) {
        List<EnumItemVO> list = new ArrayList<>();
        if (values != null) {
            for (CodeEnum value : values) {
                list.add(EnumItemVO.of(value));
            }
        }
        return Collections.unmodifiableList(list);
    }

    /** 课次状态字典：8 个落库状态 + 派生展示码 PAUSED_PENDING（derived=true，不落库）。 */
    public List<EnumItemVO> lessonStatusItems() {
        List<EnumItemVO> list = new ArrayList<>(items(LessonStatus.values()));
        list.add(EnumItemVO.derived(LessonStatusView.PAUSED_PENDING, LessonStatusView.PAUSED_PENDING_LABEL));
        return Collections.unmodifiableList(list);
    }

    /** 操作动作字典：每项额外带 objectType。 */
    public List<EnumItemVO> actionItems() {
        List<EnumItemVO> list = new ArrayList<>();
        for (OperationAction action : OperationAction.values()) {
            list.add(EnumItemVO.ofAction(action));
        }
        return Collections.unmodifiableList(list);
    }
}
