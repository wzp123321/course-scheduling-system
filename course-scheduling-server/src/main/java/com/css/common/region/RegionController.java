package com.css.common.region;

import com.css.common.web.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** POST /api/meta/regions 省市区联动接口。 */
@RestController
@RequestMapping("/api/meta")
public class RegionController {

    private final RegionService regionService;

    public RegionController(RegionService regionService) {
        this.regionService = regionService;
    }

    @PostMapping("/regions")
    public ApiResponse<List<RegionVO>> regions(@RequestBody(required = false) RegionQuery query) {
        return ApiResponse.ok(regionService.list(query));
    }
}
