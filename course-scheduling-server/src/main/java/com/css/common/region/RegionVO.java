package com.css.common.region;

/** 行政区划联动项：code 为 6 位国标代码，level 1 省 / 2 市 / 3 区县。 */
public record RegionVO(String code, String name, String parentCode, int level) {
}
