package com.jang.mcp.starter.autoconfigure;

import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.util.ArgumentConverter;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.util.ToolNameValidator;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;

/** All enabled transports use the same tools in deterministic name order. */
record McpToolCatalog(List<McpToolBinding> tools) {

    static McpToolCatalog create(Collection<McpToolProvider<?>> providers, Duration timeout,
                                 ArgumentConverter.Mapper mapper) {
        var byName = new TreeMap<String, McpToolBinding>();
        for (var provider : providers) {
            var binding = McpToolBinding.bind(provider, timeout, mapper);
            ToolNameValidator.validate(binding.name(), true);
            if (byName.putIfAbsent(binding.name(), binding) != null) {
                throw new IllegalArgumentException("Duplicate MCP tool name: " + binding.name());
            }
        }
        return new McpToolCatalog(List.copyOf(byName.values()));
    }

    static McpSchema.Tool definition(McpToolBinding binding) {
        return McpSchema.Tool.builder(binding.name(), binding.schema())
                .description(binding.description()).build();
    }

    static McpSchema.CallToolResult call(McpToolBinding binding, McpSchema.CallToolRequest request) {
        var result = binding.call(request.arguments());
        return McpSchema.CallToolResult.builder().addTextContent(result.text()).isError(result.error()).build();
    }
}
