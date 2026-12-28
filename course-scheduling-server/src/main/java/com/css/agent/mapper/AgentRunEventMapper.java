package com.css.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.agent.entity.AgentRunEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * agent_run_event 表 Mapper。
 */
@Mapper
public interface AgentRunEventMapper extends BaseMapper<AgentRunEvent> {

    /** 当前 run 已持久化的最大序号；无事件为 0。调用方须持有 per-run 串行锁。 */
    @Select("SELECT COALESCE(MAX(seq), 0) FROM css_agent_run_event WHERE run_id = #{runId}")
    int maxSeq(@Param("runId") Long runId);

    /** 按 seq 升序取 afterSeq 之后的事件，用于 SSE 断线补发。 */
    @Select("SELECT *, create_time AS created_at FROM css_agent_run_event "
            + "WHERE run_id = #{runId} AND seq > #{afterSeq} ORDER BY seq ASC")
    List<AgentRunEvent> selectAfter(@Param("runId") Long runId, @Param("afterSeq") int afterSeq);
}
