package com.jang.mcp.starter.autoconfigure;

import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpServer;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsFeature;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;
import io.modelcontextprotocol.modern.server.transport.HttpServletMcpTransport;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.util.LinkedHashMap;

/** The 2026-07-28 protocol uses server/discover and per-request metadata. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "mcp.server", name = "http-mode", havingValue = "modern")
class ModernHttpConfiguration {

    @Bean
    ServletRegistrationBean<HttpServletMcpTransport> mcpModernServletRegistration(
            McpProperties properties, @Lazy McpSyncToolRepository tools) {
        var info = McpSchema.Implementation.builder(properties.getName(), properties.getVersion()).build();
        var server = McpServer.builder().serverInfo(info).feature(ToolsFeature.ofSync(tools)).build();
        var servlet = HttpServletMcpTransport.builder(server)
                .endpoint(properties.getBaseUrl())
                .httpHeaderValidator(McpAutoConfiguration.validator(properties))
                .build();
        return new ServletRegistrationBean<>(servlet, properties.getBaseUrl());
    }

    @Bean
    McpSyncToolRepository mcpModernTools(McpToolCatalog catalog) {
        var tools = new LinkedHashMap<String, McpSyncTool>();
        for (var binding : catalog.tools()) {
            var definition = McpSchema.Tool.builder(binding.name(), binding.schema())
                    .description(binding.description()).build();
            tools.put(binding.name(), McpSyncTool.of(definition, (ctx, request) -> {
                var result = binding.call(request.arguments());
                return McpSyncResponse.result(McpSchema.CallToolResult.builder()
                        .addContent(McpSchema.TextContent.builder(result.text()).build())
                        .isError(result.error()).build());
            }));
        }

        var page = ToolsPage.of(tools.values().stream().map(McpSyncTool::definition).toList());
        return new McpSyncToolRepository() {
            @Override
            public ToolsPage list(McpRequestContext ctx, String cursor) {
                if (cursor != null) throw McpException.invalidParams("Unknown tool cursor");
                return page;
            }

            @Override
            public McpSyncTool find(McpRequestContext ctx, String name) {
                return tools.get(name);
            }
        };
    }
}
