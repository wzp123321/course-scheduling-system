package com.css.common.meta;

import com.css.common.meta.vo.EnumItemVO;
import com.css.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 元数据接口：GET /api/meta/enums 枚举字典。
 */
@RestController
@RequestMapping("/api/meta")
public class MetaController {

    private final MetaService metaService;

    public MetaController(MetaService metaService) {
        this.metaService = metaService;
    }

    @PostMapping("/enums")
    public ApiResponse<Map<String, List<EnumItemVO>>> enums() {
        return ApiResponse.ok(metaService.dictionary());
    }
}
