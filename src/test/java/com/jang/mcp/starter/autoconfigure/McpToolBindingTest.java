package com.jang.mcp.starter.autoconfigure;

import com.jang.mcp.starter.tool.McpToolProvider;
import io.modelcontextprotocol.json.McpJsonDefaults;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(5)
class McpToolBindingTest {

    static class SlowTool implements McpToolProvider<Void> {
        final CountDownLatch interrupted = new CountDownLatch(1);
        public String getName() { return "slow"; }
        public String getDescription() { return "Wait until interrupted"; }

        public String execute(Void ignored) {
            try {
                new CountDownLatch(1).await();
                throw new AssertionError();
            } catch (InterruptedException e) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
                return "late";
            }
        }
    }

    @Test
    void globalDeadlineInterruptsRunningWork() throws Exception {
        var tool = new SlowTool();
        var binding = McpToolBinding.bind(tool, Duration.ofMillis(250), McpJsonDefaults.getMapper()::convertValue);
        var result = binding.call(null);
        assertTrue(result.error());
        assertTrue(result.text().contains("250ms"));
        assertTrue(tool.interrupted.await(1, TimeUnit.SECONDS));
    }

    @Test
    void perToolTimeoutOverridesGlobalDeadline() {
        var tool = new SlowTool() {
            public Duration getTimeout() { return Duration.ofMillis(100); }
        };
        var binding = McpToolBinding.bind(tool, Duration.ofSeconds(30), McpJsonDefaults.getMapper()::convertValue);
        assertTrue(binding.call(Map.of()).text().contains("100ms"));
    }

    @Test
    void failureDoesNotExposeApplicationDetails() {
        var tool = new SlowTool() {
            public String execute(Void ignored) { throw new IllegalStateException("internal details"); }
        };
        var result = McpToolBinding.bind(tool, Duration.ofSeconds(1), McpJsonDefaults.getMapper()::convertValue).call(null);
        assertTrue(result.error());
        assertFalse(result.text().contains("internal details"));
    }

    @Test
    void rejectsInvalidTimeoutBeforeCallingTheTool() {
        assertThrows(IllegalArgumentException.class,
                () -> McpToolBinding.bind(new SlowTool(), Duration.ZERO, McpJsonDefaults.getMapper()::convertValue));
    }

    @Test
    void rejectsDuplicateToolNames() {
        var error = assertThrows(IllegalArgumentException.class, () ->
                McpToolCatalog.create(List.of(new SlowTool(), new SlowTool()),
                        Duration.ofSeconds(1), McpJsonDefaults.getMapper()::convertValue));
        assertTrue(error.getMessage().contains("slow"));
    }
}
