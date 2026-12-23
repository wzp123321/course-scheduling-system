package com.css.common.trace;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * TraceContext 单测（tasks 1.3）：默认 null、set/get/clear、with 返回值与旧值恢复、
 * 嵌套恢复外层、异常路径不泄漏。
 */
class TraceContextTest {

    @AfterEach
    void clearAfterEach() {
        TraceContext.clear();
    }

    @Test
    void unsetContextIsNull() {
        assertNull(TraceContext.get());
        TraceContext.clear();
        assertNull(TraceContext.get());
    }

    @Test
    void setGetAndClearManageCurrentThreadValue() {
        TraceContext.set("trace-001");
        assertEquals("trace-001", TraceContext.get());

        TraceContext.set(null);
        assertNull(TraceContext.get());

        TraceContext.set("trace-002");
        TraceContext.clear();
        assertNull(TraceContext.get());
    }

    @Test
    void withReturnsValueAndRestoresPreviousNullOrOuterValue() {
        Object result = TraceContext.with("trace-with", () -> "ok");
        assertEquals("ok", result);
        assertNull(TraceContext.get(), "with 结束后应恢复为未设置（null）");

        TraceContext.set("outer");
        AtomicReference<String> seen = new AtomicReference<>();
        String inner = TraceContext.with("inner", () -> {
            seen.set(TraceContext.get());
            return "done";
        });
        assertEquals("inner", seen.get());
        assertEquals("done", inner);
        assertEquals("outer", TraceContext.get(), "with 结束后应恢复外层旧值");

        assertNull(TraceContext.with(null, TraceContext::get), "with(null) 执行期间应为 null");
        assertEquals("outer", TraceContext.get(), "with(null) 结束后仍应恢复外层旧值");
    }

    @Test
    void nestedWithRestoresEachOuterFrame() {
        TraceContext.set("root");
        String observed = TraceContext.with("level-1", () -> {
            assertEquals("level-1", TraceContext.get());
            String inner = TraceContext.with("level-2", () -> {
                assertEquals("level-2", TraceContext.get());
                return "inner-result";
            });
            assertEquals("level-1", TraceContext.get());
            return inner;
        });
        assertEquals("inner-result", observed);
        assertEquals("root", TraceContext.get());
    }

    @Test
    void withRestoresPreviousValueEvenWhenActionThrows() {
        TraceContext.set("before");
        IllegalStateException boom = new IllegalStateException("boom");
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> TraceContext.with("failing-trace", () -> {
                    assertEquals("failing-trace", TraceContext.get());
                    throw boom;
                }));
        assertSame(boom, thrown, "异常应原样抛出");
        assertEquals("before", TraceContext.get(), "异常路径也必须恢复旧值");

        TraceContext.clear();
        assertThrows(IllegalStateException.class, () -> TraceContext.with("failing-from-null", () -> {
            throw new IllegalStateException("boom2");
        }));
        assertNull(TraceContext.get(), "未设置旧值的异常路径最终应为 null");
    }
}
