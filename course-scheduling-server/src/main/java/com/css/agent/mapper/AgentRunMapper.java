package com.css.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.agent.entity.AgentRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * agent_run 表 Mapper。
 * <p>生成列 running_conversation_id 不在实体中，插入/更新不得包含该列。</p>
 */
@Mapper
public interface AgentRunMapper extends BaseMapper<AgentRun> {

    /** 锁定单个 run 行（配额预留/结算与终态迁移的串行点）。 */
    @Select("SELECT *, create_time AS created_at, update_time AS updated_at FROM css_agent_run "
            + "WHERE id = #{id} FOR UPDATE")
    AgentRun selectForUpdate(@Param("id") Long id);

    /** 教师某日已结算 token + 当前预留（已含所有 run 的 reserved_tokens）。 */
    @Select("SELECT COALESCE(SUM(total_tokens + reserved_tokens), 0) FROM css_agent_run "
            + "WHERE teacher_id = #{teacherId} AND create_time >= #{start} AND create_time < #{end}")
    long sumTokensAndReserved(@Param("teacherId") Long teacherId,
                              @Param("start") LocalDateTime start,
                              @Param("end") LocalDateTime end);

    /** 教师某日已结算 token（不含预留）。 */
    @Select("SELECT COALESCE(SUM(total_tokens), 0) FROM css_agent_run "
            + "WHERE teacher_id = #{teacherId} AND create_time >= #{start} AND create_time < #{end}")
    long sumSettledTokens(@Param("teacherId") Long teacherId,
                          @Param("start") LocalDateTime start,
                          @Param("end") LocalDateTime end);
}
