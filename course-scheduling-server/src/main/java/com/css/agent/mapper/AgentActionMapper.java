package com.css.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.css.agent.entity.AgentAction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * agent_action 表 Mapper。
 */
@Mapper
public interface AgentActionMapper extends BaseMapper<AgentAction> {

    /** 确认执行锁序：教师行锁之后再锁动作行（SELECT ... FOR UPDATE）。 */
    @Select("SELECT *, create_time AS created_at, update_time AS updated_at FROM css_agent_action "
            + "WHERE id = #{id} FOR UPDATE")
    AgentAction selectForUpdate(@Param("id") Long id);
}
