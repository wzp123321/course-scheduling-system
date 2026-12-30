package com.css.agent.service;

import com.css.agent.entity.AgentRun;
import com.css.agent.vo.AgentRunVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 运行详情路由摘要派生单测（纯单测）：有补发 / 无补发 / 空或脏 JSON 三种情况。
 */
class AgentViewMapperTest {

    private final AgentViewMapper mapper = new AgentViewMapper(new ObjectMapper());

    @Test
    void routeSummaryCountsExpansionsAndDistinctStages() {
        AgentRun run = run("{\"version\":1,\"calls\":["
                + "{\"step\":1,\"stage\":\"INITIAL\",\"mode\":\"selective\",\"toolNames\":[\"student_search\"]},"
                + "{\"step\":2,\"stage\":\"EXPANSION_1\",\"mode\":\"selective\",\"toolNames\":[\"finance_summary\"]},"
                + "{\"step\":3,\"stage\":\"EXPANSION_1\",\"mode\":\"selective\",\"toolNames\":[\"finance_summary\"]}]}");

        AgentRunVO vo = mapper.runVO(run);

        assertNotNull(vo.getRoute());
        assertEquals(List.of("INITIAL", "EXPANSION_1"), vo.getRoute().getStages());
        assertEquals(2, vo.getRoute().getExpansionCount());
    }

    @Test
    void routeSummaryReportsZeroExpansionsWhenOnlyInitialStage() {
        AgentRun run = run("{\"version\":1,\"calls\":["
                + "{\"step\":1,\"stage\":\"INITIAL\",\"mode\":\"selective\",\"toolNames\":[\"student_search\"]}]}");

        AgentRunVO vo = mapper.runVO(run);

        assertEquals(List.of("INITIAL"), vo.getRoute().getStages());
        assertEquals(0, vo.getRoute().getExpansionCount());
    }

    @Test
    void routeSummaryIsEmptyForMissingOrBrokenJson() {
        AgentRunVO missing = mapper.runVO(run(null));
        assertEquals(List.of(), missing.getRoute().getStages());
        assertEquals(0, missing.getRoute().getExpansionCount());

        AgentRunVO blank = mapper.runVO(run("   "));
        assertEquals(List.of(), blank.getRoute().getStages());
        assertEquals(0, blank.getRoute().getExpansionCount());

        AgentRunVO broken = mapper.runVO(run("{not-json"));
        assertEquals(List.of(), broken.getRoute().getStages());
        assertEquals(0, broken.getRoute().getExpansionCount());

        AgentRunVO noCalls = mapper.runVO(run("{\"version\":1}"));
        assertEquals(List.of(), noCalls.getRoute().getStages());
        assertEquals(0, noCalls.getRoute().getExpansionCount());
    }

    private AgentRun run(String toolRouteJson) {
        AgentRun run = new AgentRun();
        run.setId(1L);
        run.setConversationId(2L);
        run.setArea("admin");
        run.setStatus("COMPLETED");
        run.setModel("fake-model");
        run.setToolRouteJson(toolRouteJson);
        return run;
    }
}
