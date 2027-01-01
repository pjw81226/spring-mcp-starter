package com.jang.mcp.starter.util;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.jang.mcp.starter.annotation.McpParameter;
import io.modelcontextprotocol.json.McpJsonDefaults;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class McpSchemaGeneratorTest {

    // -- Test Records --

    public record SimpleParams(
            @McpParameter(description = "User name", required = true)
            String name,
            @McpParameter(description = "User age", required = false)
            Integer age
    ) {}

    public record AllTypesParams(
            @McpParameter(description = "a string") String text,
            @McpParameter(description = "an int") int intVal,
            @McpParameter(description = "an integer") Integer integerVal,
            @McpParameter(description = "a long") long longVal,
            @McpParameter(description = "a Long") Long longWrapperVal,
            @McpParameter(description = "a float") float floatVal,
            @McpParameter(description = "a double") double doubleVal,
            @McpParameter(description = "a boolean") boolean boolVal,
            @McpParameter(description = "a Boolean") Boolean boolWrapperVal
    ) {}

    public record NoAnnotationParams(
            String username,
            int count
    ) {}

    public record ListParam(
            @McpParameter(description = "tags list")
            List<String> tags
    ) {}

    // -- Tests --

    @Test
    @DisplayName("null parameterType returns empty schema")
    void nullParameterType() {
        Map<String, Object> schema = McpSchemaGenerator.generate(null);

        assertEquals("object", schema.get("type"));
        assertNotNull(schema.get("properties"));
        assertTrue(((Map<?, ?>) schema.get("properties")).isEmpty());
        assertNull(schema.get("required"));
    }

    @Test
    @DisplayName("Record with @McpParameter generates correct properties and required list")
    @SuppressWarnings("unchecked")
    void simpleParamsSchema() {
        Map<String, Object> schema = McpSchemaGenerator.generate(SimpleParams.class);

        assertEquals("object", schema.get("type"));

        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        assertNotNull(properties);
        assertEquals(2, properties.size());

        // name field
        Map<String, Object> nameField = (Map<String, Object>) properties.get("name");
        assertEquals("string", nameField.get("type"));
        assertEquals("User name", nameField.get("description"));

        // age field
        Map<String, Object> ageField = (Map<String, Object>) properties.get("age");
        assertEquals("integer", ageField.get("type"));
        assertEquals("User age", ageField.get("description"));

        // required - only "name" (age is required=false)
        List<String> required = (List<String>) schema.get("required");
        assertNotNull(required);
        assertEquals(1, required.size());
        assertTrue(required.contains("name"));
        assertFalse(required.contains("age"));
    }

    @Test
    @DisplayName("All Java types are correctly mapped to JSON Schema types")
    @SuppressWarnings("unchecked")
    void allTypesMapping() {
        Map<String, Object> schema = McpSchemaGenerator.generate(AllTypesParams.class);
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertEquals("string", ((Map<String, Object>) properties.get("text")).get("type"));
        assertEquals("integer", ((Map<String, Object>) properties.get("intVal")).get("type"));
        assertEquals("integer", ((Map<String, Object>) properties.get("integerVal")).get("type"));
        assertEquals("integer", ((Map<String, Object>) properties.get("longVal")).get("type"));
        assertEquals("integer", ((Map<String, Object>) properties.get("longWrapperVal")).get("type"));
        assertEquals("number", ((Map<String, Object>) properties.get("floatVal")).get("type"));
        assertEquals("number", ((Map<String, Object>) properties.get("doubleVal")).get("type"));
        assertEquals("boolean", ((Map<String, Object>) properties.get("boolVal")).get("type"));
        assertEquals("boolean", ((Map<String, Object>) properties.get("boolWrapperVal")).get("type"));
    }

    @Test
    @DisplayName("Fields without @McpParameter are still included but without description")
    @SuppressWarnings("unchecked")
    void noAnnotationFields() {
        Map<String, Object> schema = McpSchemaGenerator.generate(NoAnnotationParams.class);
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertEquals(2, properties.size());

        Map<String, Object> usernameField = (Map<String, Object>) properties.get("username");
        assertEquals("string", usernameField.get("type"));
        assertNull(usernameField.get("description"));

        // No required list since no @McpParameter annotation
        assertNull(schema.get("required"));
    }

    @Test
    @DisplayName("List type fields are mapped to 'array'")
    @SuppressWarnings("unchecked")
    void listTypeMapping() {
        Map<String, Object> schema = McpSchemaGenerator.generate(ListParam.class);
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        Map<String, Object> tagsField = (Map<String, Object>) properties.get("tags");
        assertEquals("array", tagsField.get("type"));
    }

    enum Status { OPEN, DONE }

    record Item(@McpParameter(description = "State") Status status, int[] scores) {}

    record Batch(@JsonProperty("all_items") List<Item> items, @JsonIgnore String ignored) {
        static final String CONSTANT = "not an input";
    }

    record Node(String name, List<Node> children) {}

    @Test
    void voidClassHasNoFields() {
        assertEquals(McpSchemaGenerator.generate(null), McpSchemaGenerator.generate(Void.class));
    }

    @Test
    void nestedSchemasDescribeOnlyBindableParameters() {
        var schema = McpSchemaGenerator.generate(Batch.class);
        assertEquals(Set.of("all_items"), ((Map<?, ?>) schema.get("properties")).keySet());
        var validator = McpJsonDefaults.getSchemaValidator();
        assertTrue(validator.validate(schema, Map.of("all_items", List.of(
                Map.of("status", "OPEN", "scores", List.of(1, 2))))).valid());
        for (var invalid : List.of(Map.of("status", "OTHER"), Map.of("scores", List.of()),
                Map.of("status", "OPEN", "scores", List.of("wrong")))) {
            assertFalse(validator.validate(schema, Map.of("all_items", List.of(invalid))).valid());
        }
    }

    @Test
    void recursiveRecordsReuseTheirSchema() {
        var schema = McpSchemaGenerator.generate(Node.class);
        var validator = McpJsonDefaults.getSchemaValidator();
        assertTrue(validator.validate(schema, Map.of("children", List.of(Map.of("name", "child")))).valid());
        assertFalse(validator.validate(schema, Map.of("children", List.of(Map.of("name", 1)))).valid());
    }
}
