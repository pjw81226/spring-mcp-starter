package com.jang.mcp.starter.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jang.mcp.starter.controller.McpSseTransportFactory;
import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.tool.builtin.ApiSpecMcpTool;
import com.jang.mcp.starter.tool.builtin.BackendLogMcpTool;
import com.jang.mcp.starter.util.ArgumentConverter;
import com.jang.mcp.starter.util.McpSchemaGenerator;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletSseServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.ServletContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.jang.mcp.starter.controller.McpSseTransportFactory.endpoint;

@AutoConfiguration
@ConditionalOnClass({ServletContext.class, McpServer.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mcp.server", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(McpProperties.class)
@SuppressWarnings("deprecation") // HTTP+SSE support for existing clients
public class McpAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(McpAutoConfiguration.class);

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

    @Bean(destroyMethod = "closeGracefully")
    public McpSyncServer mcpSyncServer(HttpServletSseServerTransportProvider transportProvider,
            List<McpToolProvider<?>> providers, ObjectProvider<ObjectMapper> mappers, McpProperties properties) {
        var server = McpServer.sync(transportProvider)
                .serverInfo(properties.getName(), properties.getVersion())
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build());

        for (var provider : providers) {
            register(server, provider, mappers.getIfUnique(), properties.getToolTimeout());
        }
        return server.build();
    }

    private static <T> void register(McpServer.SyncSpecification<?> server, McpToolProvider<T> provider,
            ObjectMapper mapper, Duration defaultTimeout) {
        Class<T> type = provider.getParameterType();
        var tool = McpSchema.Tool.builder(provider.getName(), McpSchemaGenerator.generate(type))
                .description(provider.getDescription()).build();
        Duration timeout = Objects.requireNonNullElse(provider.getTimeout(), defaultTimeout);
        server.toolCall(tool, (exchange, request) -> {
            try {
                var arguments = request.arguments() != null ? request.arguments() : Map.<String, Object>of();
                T params = type == null || type == Void.class ? null : mapper != null
                        ? ArgumentConverter.convert(arguments, type, mapper)
                        : McpJsonDefaults.getMapper().convertValue(arguments, type);
                String result = CompletableFuture.supplyAsync(() -> provider.execute(params))
                        .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS).join();
                return McpSchema.CallToolResult.builder().addTextContent(result).build();
            } catch (Exception e) {
                log.error("MCP tool '{}' failed", tool.name(), e);
                String message = e.getCause() instanceof TimeoutException
                        ? "Tool timed out after " + timeout : "Tool execution failed";
                return McpSchema.CallToolResult.builder().addTextContent(message).isError(true).build();
            }
        });
    }
}
