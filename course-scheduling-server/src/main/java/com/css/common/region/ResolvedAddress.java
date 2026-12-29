package com.css.common.region;

/** 地址解析结果：省 / 市 / 区县三级行政区划与剩余详细地址。 */
public record ResolvedAddress(
        String provinceCode,
        String provinceName,
        String cityCode,
        String cityName,
        String districtCode,
        String districtName,
        String detail
) {
}
