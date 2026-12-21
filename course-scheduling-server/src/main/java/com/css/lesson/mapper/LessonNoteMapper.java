package com.css.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.lesson.entity.LessonNote;
import org.apache.ibatis.annotations.Mapper;

/**
 * lesson_note 表 Mapper。
 */
@Mapper
public interface LessonNoteMapper extends BaseMapper<LessonNote> {
}
