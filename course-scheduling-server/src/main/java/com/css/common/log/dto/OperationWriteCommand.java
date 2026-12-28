package com.css.common.log.dto;

import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;

import java.util.List;

/**
 * 写操作记录的统一命令（OperationLogger.write 入参，backend-design §2.4）。
 *
 * @param teacherId     数据所属教师 ID（= 操作人 actorId；系统任务同样写数据所属教师 ID）
 * @param studentId     所属学生 ID（按学生维度合并查询用；所有操作记录均归属某个学生）
 * @param objectType    对象类型
 * @param objectId      对象 ID
 * @param action        动作
 * @param fromStatus    原状态 code（新增类动作为 null）
 * @param toStatus      新状态 code
 * @param remark        备注（可空，落库前截断到 500 字符内）
 * @param extra         扩展信息 JSON 字符串（可空）
 * @param attachmentIds 待绑定附件 ID 列表（去重后最多 3 个；仅本人、未绑定附件有效）
 * @param sourceClient  来源端；null 时取 {@code SourceClientContext.current()}
 */
public record OperationWriteCommand(
        Long teacherId, Long studentId,
        OperationObjectType objectType, Long objectId, OperationAction action,
        String fromStatus, String toStatus,
        String remark, String extra,
        List<Long> attachmentIds, SourceClient sourceClient,
        String reasonType, String reasonDetail, Long reasonSourceLogId) {

    /** 兼容既有调用方：不带结构化原因。 */
    public OperationWriteCommand(Long teacherId, Long studentId,
                                 OperationObjectType objectType, Long objectId, OperationAction action,
                                 String fromStatus, String toStatus,
                                 String remark, String extra,
                                 List<Long> attachmentIds, SourceClient sourceClient) {
        this(teacherId, studentId, objectType, objectId, action, fromStatus, toStatus,
                remark, extra, attachmentIds, sourceClient, null, null, null);
    }
}
