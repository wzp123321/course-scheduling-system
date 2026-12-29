package com.css.lesson.service;

import com.css.common.enums.SourceClient;
import com.css.common.web.BizException;
import com.css.lesson.dto.LessonBatchRequest;
import com.css.lesson.dto.LessonCompleteRequest;
import com.css.lesson.dto.LessonLeaveRequest;
import com.css.lesson.vo.LessonBatchResultVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 批量办理：复用逐节完成/请假服务，外层同一事务保证任一节失败时整批回滚，避免半批成功。
 */
@Service
public class LessonBatchService {

    private final LessonService lessonService;

    public LessonBatchService(LessonService lessonService) {
        this.lessonService = lessonService;
    }

    @Transactional(rollbackFor = Exception.class)
    public LessonBatchResultVO batch(Long teacherId, SourceClient source, LessonBatchRequest req) {
        if (req == null || req.lessonIds() == null || req.lessonIds().isEmpty()) {
            throw BizException.param("lessonIds", "请选择要办理的课次");
        }
        if (req.lessonIds().size() > 100) {
            throw BizException.param("lessonIds", "一次最多办理 100 节课");
        }
        String action = req.action() == null ? "" : req.action().trim();
        boolean complete = "COMPLETED".equals(action);
        boolean leave = "LEAVE".equals(action);
        if (!complete && !leave) {
            throw BizException.param("action", "批量办理仅支持完成或请假");
        }
        for (Long id : req.lessonIds()) {
            if (id == null) {
                throw BizException.param("lessonIds", "课次 ID 不能为空");
            }
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(req.lessonIds()));
        for (Long id : ids) {
            if (complete) {
                lessonService.complete(teacherId, source, id,
                        new LessonCompleteRequest(req.remark(), req.attachmentIds(), null));
            } else {
                lessonService.leave(teacherId, source, id,
                        new LessonLeaveRequest(req.remark(), req.attachmentIds(), req.reasonType(), req.reasonDetail()));
            }
        }
        return new LessonBatchResultVO(ids.size(), ids);
    }
}
