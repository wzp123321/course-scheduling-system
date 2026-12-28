package com.css.slot.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.slot.dto.SlotSaveRequest;
import com.css.slot.dto.SlotSortRequest;
import com.css.slot.service.SlotService;
import com.css.slot.vo.SlotVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 时段模板接口（api-contract.md §6）：列表、新增、编辑、删除、排序。
 * 教师身份只取自令牌（@CurrentTeacher），写请求 X-Source-Client 由 SourceClientFilter 统一校验。
 */
@RestController
@RequestMapping("/api/slots")
public class SlotController {

    private final SlotService slotService;

    public SlotController(SlotService slotService) {
        this.slotService = slotService;
    }

    @PostMapping
    public ApiResponse<List<SlotVO>> list(@CurrentTeacher LoginTeacher teacher) {
        return ApiResponse.ok(slotService.list(teacher.id()));
    }

    @PostMapping("/create")
    public ApiResponse<SlotVO> create(@CurrentTeacher LoginTeacher teacher,
                                      @Valid @RequestBody SlotSaveRequest req) {
        return ApiResponse.ok(slotService.create(teacher.id(), req));
    }

    @PostMapping("/sort")
    public ApiResponse<List<SlotVO>> sort(@CurrentTeacher LoginTeacher teacher,
                                          @Valid @RequestBody SlotSortRequest req) {
        return ApiResponse.ok(slotService.sort(teacher.id(), req));
    }

    @PostMapping("/{id}")
    public ApiResponse<SlotVO> update(@CurrentTeacher LoginTeacher teacher,
                                      @PathVariable("id") Long slotId,
                                      @Valid @RequestBody SlotSaveRequest req) {
        return ApiResponse.ok(slotService.update(teacher.id(), slotId, req));
    }

    @PostMapping("/{id}/delete")
    public ApiResponse<Void> delete(@CurrentTeacher LoginTeacher teacher,
                                    @PathVariable("id") Long slotId) {
        slotService.delete(teacher.id(), slotId);
        return ApiResponse.ok();
    }
}
