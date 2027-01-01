package com.jang.mcp.starter.util;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.jang.mcp.starter.annotation.McpParameter;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Generates the input schema used for discovery and SDK validation. */
public final class McpSchemaGenerator {

    private final Function<Class<?>, Map<String, String>> propertyNames;

    private McpSchemaGenerator(Function<Class<?>, Map<String, String>> propertyNames) {
        this.propertyNames = propertyNames;
    }

    public static Map<String, Object> generate(Class<?> type) {
        return generate(type, ignored -> Map.of());
    }

    public static Map<String, Object> generate(Class<?> type, Function<Class<?>, Map<String, String>> propertyNames) {
        if (type == null || type == Void.class || type == void.class) {
            return Map.of("type", "object", "properties", Map.of());
        }
        return new McpSchemaGenerator(propertyNames).object(type, "#", new HashMap<>());
    }

    private Map<String, Object> object(Class<?> type, String path, Map<Class<?>, String> ancestors) {
        if (ancestors.containsKey(type)) {
            return Map.of("$ref", ancestors.get(type));
        }
        ancestors.put(type, path);
        var names = propertyNames.apply(type);
        var properties = new LinkedHashMap<String, Object>();
        var required = new ArrayList<String>();
        for (var field : type.getDeclaredFields()) {
            var ignored = field.getAnnotation(JsonIgnore.class);
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic() || (ignored != null && ignored.value())) {
                continue;
            }

            var jsonName = field.getAnnotation(JsonProperty.class);
            String fallback = jsonName != null && !jsonName.value().isEmpty() ? jsonName.value() : field.getName();
            String name = names.getOrDefault(field.getName(), fallback);
            String pointer = name.replace("~", "~0").replace("/", "~1");
            var schema = new LinkedHashMap<>(describe(field.getGenericType(), path + "/properties/" + pointer, ancestors));
            var parameter = field.getAnnotation(McpParameter.class);
            if (parameter != null) {
                schema.put("description", parameter.description());
                if (parameter.required()) required.add(name);
            }
            properties.put(name, schema);
        }
        ancestors.remove(type);
        var schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) schema.put("required", required);
        return schema;
    }

    private Map<String, Object> describe(Type type, String path, Map<Class<?>, String> ancestors) {
        if (type instanceof ParameterizedType generic && generic.getRawType() instanceof Class<?> raw) {
            var parameters = generic.getActualTypeArguments();
            if (Collection.class.isAssignableFrom(raw) && parameters.length == 1) {
                return Map.of("type", "array", "items", describe(parameters[0], path + "/items", ancestors));
            }
            if (Map.class.isAssignableFrom(raw) && parameters.length == 2) {
                return Map.of("type", "object", "additionalProperties",
                        describe(parameters[1], path + "/additionalProperties", ancestors));
            }
            type = raw;
        }
        if (!(type instanceof Class<?> cls) || cls == Object.class) return Map.of();
        if (cls.isRecord()) return object(cls, path, ancestors);
        if (cls.isArray()) {
            return Map.of("type", "array", "items", describe(cls.getComponentType(), path + "/items", ancestors));
        }
        if (cls.isEnum()) {
            var names = Arrays.stream(cls.getEnumConstants()).map(value -> ((Enum<?>) value).name()).toList();
            return Map.of("type", "string", "enum", names);
        }
        if (cls == int.class || cls == Integer.class || cls == long.class || cls == Long.class
                || cls == short.class || cls == Short.class || cls == byte.class || cls == Byte.class
                || cls == BigInteger.class) {
            return Map.of("type", "integer");
        }
        if (cls == float.class || cls == double.class || Number.class.isAssignableFrom(cls)) {
            return Map.of("type", "number");
        }
        if (cls == boolean.class || cls == Boolean.class) return Map.of("type", "boolean");
        if (Collection.class.isAssignableFrom(cls)) return Map.of("type", "array");
        if (Map.class.isAssignableFrom(cls)) return Map.of("type", "object");
        return Map.of("type", "string");
    }
}
