package com.jang.mcp.starter.autoconfigure;

import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.util.ArgumentConverter;
import com.jang.mcp.starter.util.McpSchemaGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** The same typed invocation and deadline apply to every servlet transport. */
record McpToolBinding(String name, String description, Map<String, Object> schema,
                      Function<Map<String, Object>, Result> handler) {

    private static final Logger log = LoggerFactory.getLogger(McpToolBinding.class);

    record Result(String text, boolean error) {}

    static <T> McpToolBinding bind(McpToolProvider<T> tool, Duration defaultTimeout, ArgumentConverter.Mapper mapper) {
        var timeout = Objects.requireNonNullElse(tool.getTimeout(), defaultTimeout);
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Timeout must be positive for tool '" + tool.getName() + "'");
        }
        Class<T> type = tool.getParameterType();
        var schema = McpSchemaGenerator.generate(type, mapper::propertyNames);
        return new McpToolBinding(tool.getName(), tool.getDescription(), schema,
                arguments -> invoke(tool, type, arguments, mapper, timeout));
    }

    Result call(Map<String, Object> arguments) {
        return handler.apply(arguments == null ? Map.of() : arguments);
    }

    private static <T> Result invoke(McpToolProvider<T> tool, Class<T> type, Map<String, Object> arguments,
                                     ArgumentConverter.Mapper mapper, Duration timeout) {
        T params;
        try {
            params = ArgumentConverter.map(arguments, type, mapper);
        } catch (RuntimeException e) {
            return new Result("Invalid arguments for tool '" + tool.getName() + "'", true);
        }
        return Mono.fromCallable(() -> new Result(Objects.requireNonNull(tool.execute(params)), false))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(timeout, Mono.fromSupplier(() -> {
                    String duration = timeout.toMillis() > 0 ? timeout.toMillis() + "ms" : timeout.toString();
                    return new Result("Tool '" + tool.getName() + "' timed out after " + duration, true);
                }))
                .onErrorResume(e -> {
                    log.error("MCP tool '{}' failed", tool.getName(), e);
                    return Mono.just(new Result("Tool '" + tool.getName() + "' failed", true));
                })
                .block();
    }
}
