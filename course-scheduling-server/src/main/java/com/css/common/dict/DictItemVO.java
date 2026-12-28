package com.css.common.dict;

/** 字典项：停用的项也返回，供历史数据和操作记录解析标签；新建/筛选只消费 enabled=true 的项。 */
public record DictItemVO(String code, String label, int sortOrder, boolean enabled) {
}
