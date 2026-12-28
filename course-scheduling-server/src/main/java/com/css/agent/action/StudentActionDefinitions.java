package com.css.agent.action;

import com.css.agent.action.payload.StudentCreatePayload;
import com.css.agent.action.payload.StudentUpdatePayload;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentFieldChangeVO;
import com.css.agent.vo.AgentImpactVO;
import com.css.agent.vo.AgentResultFieldVO;
import com.css.agent.vo.AgentResultObjectVO;
import com.css.common.web.BizException;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 学生建档/编辑的可执行动作定义（共享 StudentService 校验，预览不写）。 */
public class StudentActionDefinitions {

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String genderNorm(String g) {
        return g == null || g.isBlank() ? "" : g.trim();
    }

    private static List<PriceItemRequest> priceItems(StudentCreatePayload p) {
        List<PriceItemRequest> list = new ArrayList<>();
        if (p.prices() != null) {
            for (StudentCreatePayload.PricePayload pp : p.prices()) {
                list.add(new PriceItemRequest(pp.subjectId(), pp.unitPrice()));
            }
        }
        return list;
    }

    @Component
    public static class StudentCreateDefinition implements ExecutableActionDefinition<StudentCreatePayload> {
        private final StudentService studentService;
        private final DictService dictService;

        public StudentCreateDefinition(StudentService studentService, DictService dictService) {
            this.studentService = studentService;
            this.dictService = dictService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.STUDENT_CREATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<StudentCreatePayload> payloadType() {
            return StudentCreatePayload.class;
        }

        @Override
        public ActionTarget target(StudentCreatePayload p) {
            return new ActionTarget("NEW_STUDENT", null);
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, StudentCreatePayload p) {
            studentService.validateCreateRequest(toRequest(p));
            String gradeCode = dictService.requireEnabled(DictType.GRADE, p.gradeCode(),
                    "gradeCode", "请选择有效的年级");
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            changes.add(new AgentFieldChangeVO("name", "姓名", null, p.name()));
            changes.add(new AgentFieldChangeVO("gender", "性别", null, genderNorm(p.gender())));
            changes.add(new AgentFieldChangeVO("gradeCode", "年级", null,
                    dictService.labelOf(DictType.GRADE, gradeCode)));
            changes.add(new AgentFieldChangeVO("address", "家庭住址", null, nvl(p.address())));
            changes.add(new AgentFieldChangeVO("parentName", "家长联系人", null, nvl(p.parentName())));
            changes.add(new AgentFieldChangeVO("parentPhone", "家长电话", null, nvl(p.parentPhone())));
            changes.add(new AgentFieldChangeVO("school", "就读学校", null, nvl(p.school())));
            changes.add(new AgentFieldChangeVO("remark", "备注", null, nvl(p.remark())));
            if (p.prices() != null) {
                for (StudentCreatePayload.PricePayload pp : p.prices()) {
                    changes.add(new AgentFieldChangeVO("price.subject." + pp.subjectId(), "学科收费标准",
                            null, pp.unitPrice() + " 分/节"));
                }
            }
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("AFFECTED_STUDENTS").label("新建学生")
                    .description("新增学生档案 1 人：" + p.name()).studentName(p.name()).count(1).build());
            impacts.add(AgentImpactVO.builder().type("COURSES").label("课程与收费标准")
                    .description("按学科新建在读课程与收费标准 " + (p.prices() == null ? 0 : p.prices().size()) + " 项")
                    .count(p.prices() == null ? 0 : p.prices().size()).build());
            return AgentActionPreviewVO.builder()
                    .title("新建学生档案").summary("将新建学生 " + p.name() + "，并建立 "
                            + (p.prices() == null ? 0 : p.prices().size()) + " 个学科的课程与收费标准")
                    .targetType("NEW_STUDENT").targetId(null).targetLabel(p.name())
                    .changes(changes).impacts(impacts).warnings(new ArrayList<>()).build();
        }

        private StudentCreateRequest toRequest(StudentCreatePayload p) {
            return new StudentCreateRequest(p.name(), p.gender(),
                    p.gradeCode() == null ? null : p.gradeCode().trim(), nvl(p.address()), nvl(p.parentName()),
                    nvl(p.parentPhone()), nvl(p.school()), nvl(p.remark()), priceItems(p));
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, StudentCreatePayload p) {
            StudentCreateRequest req = toRequest(p);
            StudentDetailVO detail = studentService.create(ctx.getTeacherId(), req);
            return ActionBusinessResult.success(detail);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, StudentCreatePayload p) {
            StudentDetailVO detail = (StudentDetailVO) businessResult;
            return AgentActionResultVO.builder().summary("已新建学生 " + detail.name())
                    .fields(List.of(new AgentResultFieldVO("学生ID", String.valueOf(detail.id())),
                            new AgentResultFieldVO("姓名", detail.name()),
                            new AgentResultFieldVO("状态", detail.statusLabel())))
                    .objects(List.of(new AgentResultObjectVO("STUDENT", detail.id(), detail.name())))
                    .build();
        }
    }

    @Component
    public static class StudentUpdateDefinition implements ExecutableActionDefinition<StudentUpdatePayload> {
        private final StudentService studentService;
        private final DictService dictService;

        public StudentUpdateDefinition(StudentService studentService, DictService dictService) {
            this.studentService = studentService;
            this.dictService = dictService;
        }

        @Override
        public ActionKind kind() {
            return ActionKind.STUDENT_UPDATE;
        }

        @Override
        public Set<AgentArea> areas() {
            return Set.of(AgentArea.ADMIN);
        }

        @Override
        public Class<StudentUpdatePayload> payloadType() {
            return StudentUpdatePayload.class;
        }

        @Override
        public ActionTarget target(StudentUpdatePayload p) {
            return new ActionTarget("STUDENT", p.studentId());
        }

        @Override
        public AgentActionPreviewVO preview(AgentActionPreviewContext ctx, StudentUpdatePayload p) {
            StudentDetailVO before = studentService.detail(ctx.getTeacherId(), p.studentId());
            StudentUpdateRequest updateRequest = toRequest(p);
            studentService.validateUpdateRequest(updateRequest);
            String gradeCode = updateRequest.gradeCode().trim();
            String gradeLabel = dictService.labelOf(DictType.GRADE, gradeCode);
            List<AgentFieldChangeVO> changes = new ArrayList<>();
            addChange(changes, "name", "姓名", before.name(), p.name());
            addChange(changes, "gender", "性别", before.gender(), genderNorm(p.gender()));
            addChange(changes, "gradeCode", "年级", before.gradeLabel(), gradeLabel);
            addChange(changes, "address", "家庭住址", before.address(), nvl(p.address()));
            addChange(changes, "parentName", "家长联系人", before.parentName(), nvl(p.parentName()));
            addChange(changes, "parentPhone", "家长电话", before.parentPhone(), nvl(p.parentPhone()));
            addChange(changes, "school", "就读学校", before.school(), nvl(p.school()));
            addChange(changes, "remark", "备注", before.remark(), nvl(p.remark()));
            List<AgentImpactVO> impacts = new ArrayList<>();
            impacts.add(AgentImpactVO.builder().type("AFFECTED_STUDENTS").label("学生档案")
                    .description("仅更新档案字段，不改变状态、单价、课程与历史课次").studentId(before.id())
                    .studentName(before.name()).count(1).build());
            List<String> warnings = new ArrayList<>();
            if (changes.isEmpty()) {
                warnings.add("本次没有字段发生变化");
            }
            return AgentActionPreviewVO.builder().title("编辑学生档案")
                    .summary("将更新学生 " + before.name() + " 的 " + changes.size() + " 项档案字段")
                    .targetType("STUDENT").targetId(before.id()).targetLabel(before.name())
                    .changes(changes).impacts(impacts).warnings(warnings).build();
        }

        private static void addChange(List<AgentFieldChangeVO> changes, String field, String label,
                                      String before, String after) {
            String b = nvl(before);
            String a = nvl(after);
            if (!Objects.equals(b, a)) {
                changes.add(new AgentFieldChangeVO(field, label, b, a));
            }
        }

        private StudentUpdateRequest toRequest(StudentUpdatePayload p) {
            return new StudentUpdateRequest(p.name(), p.gender(),
                    p.gradeCode() == null ? null : p.gradeCode().trim(), nvl(p.address()), nvl(p.parentName()),
                    nvl(p.parentPhone()), nvl(p.school()), nvl(p.remark()));
        }

        @Override
        public ActionBusinessResult execute(AgentActionExecutionContext ctx, StudentUpdatePayload p) {
            StudentDetailVO detail = studentService.update(ctx.getTeacherId(), p.studentId(), toRequest(p));
            return ActionBusinessResult.success(detail);
        }

        @Override
        public AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, StudentUpdatePayload p) {
            StudentDetailVO detail = (StudentDetailVO) businessResult;
            return AgentActionResultVO.builder().summary("已更新学生 " + detail.name() + " 的档案")
                    .fields(List.of(new AgentResultFieldVO("学生ID", String.valueOf(detail.id())),
                            new AgentResultFieldVO("姓名", detail.name()),
                            new AgentResultFieldVO("状态", detail.statusLabel())))
                    .objects(List.of(new AgentResultObjectVO("STUDENT", detail.id(), detail.name())))
                    .build();
        }
    }
}
