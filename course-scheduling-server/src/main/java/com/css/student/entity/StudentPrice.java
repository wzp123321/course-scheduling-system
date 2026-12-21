package com.css.student.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学生分学科收费标准 → student_price。
 */
@Data
@TableName("student_price")
public class StudentPrice {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long subjectId;

    /** 单价（分/节）。 */
    private Integer unitPrice;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
