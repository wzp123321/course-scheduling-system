package com.css.student.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程 → course（teacher + student + subject 归属，带状态与轮次）。
 */
@Data
@TableName("course")
public class Course {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long studentId;

    private Long subjectId;

    private String status;

    private Integer round;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
