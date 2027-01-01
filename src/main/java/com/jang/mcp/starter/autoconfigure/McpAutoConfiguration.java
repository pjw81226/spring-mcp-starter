package com.jang.mcp.starter.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jang.mcp.starter.controller.McpSseTransportFactory;
import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.tool.builtin.ApiSpecMcpTool;
import com.jang.mcp.starter.tool.builtin.BackendLogMcpTool;
import com.jang.mcp.starter.util.ArgumentConverter;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletSseServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.ServletContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.jang.mcp.starter.controller.McpSseTransportFactory.endpoint;

@AutoConfiguration
@ConditionalOnClass({ServletContext.class, McpServer.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mcp.server", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(McpProperties.class)
@SuppressWarnings("deprecation") // HTTP+SSE support for existing clients
public class McpAutoConfiguration {

    @Bean
    public HttpServletSseServerTransportProvider mcpTransportProvider(McpProperties properties, ServletContext context) {
        var validator = DefaultServerTransportSecurityValidator.builder()
                .allowedOrigins(properties.getAllowedOrigins()).allowedHosts(properties.getAllowedHosts()).build();
        return McpSseTransportFactory.createTransportProvider(context.getContextPath(),
                endpoint(properties.getBaseUrl(), properties.getSseEndpoint()),
                endpoint(properties.getBaseUrl(), properties.getMessageEndpoint()), validator);
    }

    @Bean
    public ServletRegistrationBean<HttpServletSseServerTransportProvider> mcpServletRegistration(
            HttpServletSseServerTransportProvider transportProvider, McpProperties properties) {
        return McpSseTransportFactory.createServletRegistration(transportProvider,
                endpoint(properties.getBaseUrl(), properties.getSseEndpoint()),
                endpoint(properties.getBaseUrl(), properties.getMessageEndpoint()));
    }

    @Bean
    @ConditionalOnProperty(prefix = "mcp.server", name = "log-file-path")
    public BackendLogMcpTool backendLogMcpTool(McpProperties properties) {
        return new BackendLogMcpTool(properties.getLogFilePath());
    }

    @Bean
    @ConditionalOnProperty(prefix = "mcp.server", name = "api-docs-url")
    public ApiSpecMcpTool apiSpecMcpTool(McpProperties properties) {
        return new ApiSpecMcpTool(properties.getApiDocsUrl());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ObjectMapper.class)
    static class Jackson2Configuration {
        @Bean
        ArgumentConverter.Mapper mcpArgumentMapper(ObjectProvider<ObjectMapper> mappers) {
            var mapper = mappers.getIfUnique();
            return mapper == null ? McpJsonDefaults.getMapper()::convertValue : mapper::convertValue;
        }
    }

    @Bean(destroyMethod = "closeGracefully")
    public McpSyncServer mcpSyncServer(HttpServletSseServerTransportProvider transportProvider,
            List<McpToolProvider<?>> providers, ObjectProvider<ArgumentConverter.Mapper> mappers, McpProperties properties) {
        var server = McpServer.sync(transportProvider)
                // Servlet requests already run on blocking threads. Only the tool needs a worker.
                .immediateExecution(true)
                .serverInfo(properties.getName(), properties.getVersion())
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build());

        var mapper = mappers.getIfAvailable(() -> McpJsonDefaults.getMapper()::convertValue);
        for (var provider : providers) {
            var binding = McpToolBinding.bind(provider, properties.getToolTimeout(), mapper);
            var tool = McpSchema.Tool.builder(binding.name(), binding.schema())
                    .description(binding.description()).build();
            server.toolCall(tool, (exchange, request) -> {
                var result = binding.call(request.arguments());
                return McpSchema.CallToolResult.builder().addTextContent(result.text()).isError(result.error()).build();
            });
        }
        return server.build();
    }
}
