package com.css.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课后记录 → lesson_note（每课次最多一条）。
 */
@Data
@TableName("css_lesson_note")
public class LessonNote {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long lessonId;

    private String content;

    private String homework;

    private String feedback;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
