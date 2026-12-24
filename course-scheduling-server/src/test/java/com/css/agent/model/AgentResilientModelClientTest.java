package com.css.agent.model;

import com.css.agent.config.AgentProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * tasks 2.8 的模型容错：有限重试/非重试错误/截止时间/短期熔断（半开成功后关闭）。
 */
class AgentResilientModelClientTest {

    private static final AgentModelResponse OK = new AgentModelResponse("ok", List.of(), "stop",
            AgentModelUsage.of(1, 1, 2));

    @Test
    void retriesRetryableFailuresWithinConfiguredCount() {
        ScriptedClient delegate = new ScriptedClient(
                new AgentModelException(AgentModelErrorKind.SERVER_ERROR, 500),
                new AgentModelException(AgentModelErrorKind.TIMEOUT),
                OK);
        AgentProperties properties = properties();
        properties.setMaxRetries(2);
        AgentResilientModelClient client = new AgentResilientModelClient(delegate, properties, new MutableClock());

        AgentModelResponse response = client.complete(request(null));

        assertEquals("ok", response.content());
        assertEquals(3, delegate.calls);
    }

    @Test
    void doesNotRetryNonRetryableInvalidResponse() {
        ScriptedClient delegate = new ScriptedClient(
                new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE), OK);
        AgentProperties properties = properties();
        properties.setMaxRetries(2);
        AgentResilientModelClient client = new AgentResilientModelClient(delegate, properties, new MutableClock());

        AgentModelException error = assertThrows(AgentModelException.class, () -> client.complete(request(null)));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, error.getKind());
        assertEquals(1, delegate.calls);
    }

    @Test
    void deadlineExceedingRunStopsFurtherRetries() {
        ScriptedClient delegate = new ScriptedClient(
                new AgentModelException(AgentModelErrorKind.SERVER_ERROR, 503), OK);
        AgentProperties properties = properties();
        properties.setMaxRetries(2);
        MutableClock clock = new MutableClock();
        AgentResilientModelClient client = new AgentResilientModelClient(delegate, properties, clock);

        AgentModelException error = assertThrows(AgentModelException.class,
                () -> client.complete(request(clock.instant().minusSeconds(1))));
        assertEquals(AgentModelErrorKind.TIMEOUT, error.getKind());
        assertEquals(1, delegate.calls);
    }

    @Test
    void consecutiveFailuresOpenCircuitAndSuccessAfterCooldownClosesIt() {
        ScriptedClient delegate = new ScriptedClient(
                new AgentModelException(AgentModelErrorKind.SERVER_ERROR, 500),
                new AgentModelException(AgentModelErrorKind.SERVER_ERROR, 500),
                OK);
        AgentProperties properties = properties();
        properties.setMaxRetries(0);
        properties.setCircuitFailureThreshold(2);
        properties.setCircuitOpenSeconds(30);
        MutableClock clock = new MutableClock();
        AgentResilientModelClient client = new AgentResilientModelClient(delegate, properties, clock);

        assertThrows(AgentModelException.class, () -> client.complete(request(null)));
        assertThrows(AgentModelException.class, () -> client.complete(request(null)));
        assertTrue(client.getCircuitBreaker().isOpen());
        AgentModelException open = assertThrows(AgentModelException.class, () -> client.complete(request(null)));
        assertEquals(AgentModelErrorKind.CIRCUIT_OPEN, open.getKind());
        assertEquals(2, delegate.calls, "熔断打开期间不得调用底层模型");

        clock.advance(Duration.ofSeconds(31));
        AgentModelResponse response = client.complete(request(null));
        assertEquals("ok", response.content());
        assertFalse(client.getCircuitBreaker().isOpen());
        assertEquals(3, delegate.calls);
    }

    @Test
    void retriesBeforeFirstDeltaAndStopsRetryingAfterDeltaEmitted() {
        AgentProperties properties = properties();
        properties.setMaxRetries(2);
        MutableClock clock = new MutableClock();

        StreamScriptedClient beforeFirstDelta = new StreamScriptedClient((req, onDelta) -> {
            throw new AgentModelException(AgentModelErrorKind.SERVER_ERROR, 500);
        }, (req, onDelta) -> {
            onDelta.accept("流式回答");
            return OK;
        });
        List<String> deltas = new ArrayList<>();
        AgentModelResponse response = new AgentResilientModelClient(beforeFirstDelta, properties, clock)
                .complete(request(null), deltas::add);
        assertEquals("ok", response.content());
        assertEquals(2, beforeFirstDelta.calls);
        assertEquals(List.of("流式回答"), deltas);

        StreamScriptedClient afterDelta = new StreamScriptedClient((req, onDelta) -> {
            onDelta.accept("已推出的半截文本");
            throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
        }, (req, onDelta) -> OK);
        List<String> partial = new ArrayList<>();
        AgentModelException error = assertThrows(AgentModelException.class,
                () -> new AgentResilientModelClient(afterDelta, properties, clock)
                        .complete(request(null), partial::add));
        assertEquals(AgentModelErrorKind.TIMEOUT, error.getKind());
        assertEquals(1, afterDelta.calls, "已向用户推出增量后禁止重试");
        assertEquals(List.of("已推出的半截文本"), partial);
    }

    private static AgentModelRequest request(Instant deadline) {
        return new AgentModelRequest("fake-model", List.of(AgentModelMessage.user("hi")),
                List.of(), null, 64, 0.2, deadline);
    }

    private static AgentProperties properties() {
        AgentProperties properties = new AgentProperties();
        properties.setMaxRetries(0);
        properties.setRetryBackoffMs(0);
        properties.setCircuitFailureThreshold(5);
        properties.setCircuitOpenSeconds(30);
        return properties;
    }

    private static final class ScriptedClient implements AgentModelClient {
        private final List<Object> script;
        private int calls;

        private ScriptedClient(Object... script) {
            this.script = new ArrayList<>(List.of(script));
        }

        @Override
        public AgentModelResponse complete(AgentModelRequest request) {
            calls++;
            Object next = script.remove(0);
            if (next instanceof AgentModelException error) {
                throw error;
            }
            return (AgentModelResponse) next;
        }
    }

    private interface StreamStep {
        AgentModelResponse run(AgentModelRequest request, Consumer<String> onDelta);
    }

    private static final class StreamScriptedClient implements AgentModelClient {
        private final List<StreamStep> script;
        private int calls;

        private StreamScriptedClient(StreamStep... script) {
            this.script = new ArrayList<>(List.of(script));
        }

        @Override
        public AgentModelResponse complete(AgentModelRequest request) {
            return complete(request, ignored -> { });
        }

        @Override
        public AgentModelResponse complete(AgentModelRequest request, Consumer<String> onDelta) {
            calls++;
            return script.remove(0).run(request, onDelta);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-12-23T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
