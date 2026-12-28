package com.css.agent.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 助手集成测试的清理工具：按依赖顺序删除助手表数据，不触碰既有业务表与 operation_log。
 * <p>测试库重建会清空整个测试库；需要真实提交/跨事务的用例可在 finally 或 @AfterEach 中调用本类，
 * 避免助手数据污染后续用例。</p>
 */
@Component
public class AgentTestDataCleaner {

    /** 删除顺序：工具调用/事件/动作/消息/运行/会话（先子后父）。 */
    public static final List<String> DELETE_ORDER = List.of(
            "css_agent_tool_call", "css_agent_run_event", "css_agent_action",
            "css_agent_message", "css_agent_run", "css_agent_conversation");

    private final JdbcTemplate jdbcTemplate;

    public AgentTestDataCleaner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 清空六张助手表（不删除 operation_log、不修改业务表）。 */
    public void cleanAll() {
        for (String table : DELETE_ORDER) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
    }

    /** 仅清理指定教师的助手数据；工具调用/事件通过该教师的 run 关联删除。 */
    public void cleanByTeacher(long teacherId) {
        jdbcTemplate.update("DELETE FROM css_agent_tool_call WHERE run_id IN "
                + "(SELECT id FROM css_agent_run WHERE teacher_id = ?)", teacherId);
        jdbcTemplate.update("DELETE FROM css_agent_run_event WHERE run_id IN "
                + "(SELECT id FROM css_agent_run WHERE teacher_id = ?)", teacherId);
        jdbcTemplate.update("DELETE FROM css_agent_action WHERE teacher_id = ?", teacherId);
        jdbcTemplate.update("DELETE FROM css_agent_message WHERE teacher_id = ?", teacherId);
        jdbcTemplate.update("DELETE FROM css_agent_run WHERE teacher_id = ?", teacherId);
        jdbcTemplate.update("DELETE FROM css_agent_conversation WHERE teacher_id = ?", teacherId);
    }
}
