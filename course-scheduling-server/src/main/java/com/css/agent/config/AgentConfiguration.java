package com.css.agent.config;

import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentResilientModelClient;
import com.css.agent.model.OpenAiCompatibleAgentModelClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * 助手运行时配置。缺少密钥/白名单时不会让主应用启动失败：只在真正调用模型前拒绝。
 */
@Configuration
@EnableConfigurationProperties(AgentProperties.class)
public class AgentConfiguration {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Bean
    public Clock agentClock() {
        return Clock.system(ZONE);
    }

    @Bean
    public AgentAvailability agentAvailability(AgentProperties properties) {
        return new AgentAvailability(properties);
    }

    @Bean
    @ConditionalOnMissingBean(AgentModelClient.class)
    public AgentModelClient agentModelClient(AgentProperties properties, ObjectMapper objectMapper, Clock agentClock) {
        return new AgentResilientModelClient(
                new OpenAiCompatibleAgentModelClient(properties, objectMapper), properties, agentClock);
    }
}
