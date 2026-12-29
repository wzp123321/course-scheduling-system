package com.css.common.region;

/** 行政区划联动查询：level 1/2/3，parentCode 为 6 位上级代码；省级可全部省略。 */
public record RegionQuery(Integer level, String parentCode) {
}
