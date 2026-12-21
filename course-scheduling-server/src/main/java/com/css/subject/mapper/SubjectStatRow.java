package com.css.subject.mapper;

import lombok.Data;

/**
 * 学科维度的跨表统计投影（非接口 VO）：当前教师名下在读/暂停学生的修读人数与单价区间。
 */
@Data
public class SubjectStatRow {

    private Long subjectId;

    private Long studentCount;

    private Integer priceMin;

    private Integer priceMax;
}
