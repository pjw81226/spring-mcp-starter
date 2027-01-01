package com.jang.mcp.starter.util;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

/** Converts a decoded MCP argument object to a tool's parameter type. */
public final class ArgumentConverter {

    private ArgumentConverter() {
    }

    @FunctionalInterface
    public interface Mapper {
        <T> T convert(Map<String, Object> arguments, Class<T> type);

        default Map<String, String> propertyNames(Class<?> type) {
            return Map.of();
        }
    }

    public static <T> T convert(Map<String, Object> arguments, Class<T> type, ObjectMapper objectMapper) {
        return map(arguments, type, objectMapper::convertValue);
    }

    public static <T> T map(Map<String, Object> arguments, Class<T> type, Mapper mapper) {
        if (type == null || type == Void.class) {
            return null;
        }
        if (arguments == null) {
            throw new IllegalArgumentException("Missing arguments for tool that expects parameters of type "
                    + type.getSimpleName());
        }
        return mapper.convert(arguments, type);
    }
}
