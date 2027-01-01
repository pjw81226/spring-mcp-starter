package com.jang.mcp.starter.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jang.mcp.starter.controller.McpSseTransportFactory;
import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.tool.builtin.ApiSpecMcpTool;
import com.jang.mcp.starter.tool.builtin.BackendLogMcpTool;
import com.jang.mcp.starter.util.ArgumentConverter;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletSseServerTransportProvider;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.ServletContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.jang.mcp.starter.controller.McpSseTransportFactory.endpoint;

@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration",
        "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
})
@ConditionalOnClass({ServletContext.class, McpServer.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mcp.server", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(McpProperties.class)
@Import(ModernHttpConfiguration.class)
public class McpAutoConfiguration {

    private static boolean configured(ConditionContext context, String key) {
        String value = context.getEnvironment().getProperty("mcp.server." + key);
        return StringUtils.hasText(value) && !"false".equalsIgnoreCase(value);
    }

    static class LogFileConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return configured(context, "log-file-path");
        }
    }

    static class ApiDocsConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return configured(context, "api-docs-url");
        }
    }

    @Bean
    @Conditional(LogFileConfigured.class)
    public BackendLogMcpTool backendLogMcpTool(McpProperties properties) {
        return new BackendLogMcpTool(properties.getLogFilePath());
    }

    @Bean
    @Conditional(ApiDocsConfigured.class)
    public ApiSpecMcpTool apiSpecMcpTool(McpProperties properties) {
        return new ApiSpecMcpTool(properties.getApiDocsUrl());
    }

    private record JacksonMapper(ArgumentConverter.Mapper delegate, Function<Class<?>, Map<String, String>> names)
            implements ArgumentConverter.Mapper {
        @Override
        public <T> T convert(Map<String, Object> arguments, Class<T> type) {
            return delegate.convert(arguments, type);
        }

        @Override
        public Map<String, String> propertyNames(Class<?> type) {
            return names.apply(type);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ObjectMapper.class)
    @ConditionalOnSingleCandidate(ObjectMapper.class)
    static class Jackson2Configuration {
        @Bean
        ArgumentConverter.Mapper mcpJackson2Mapper(ObjectMapper mapper) {
            return new JacksonMapper(mapper::convertValue, type -> {
                var bean = mapper.getDeserializationConfig().introspect(mapper.constructType(type));
                var names = new HashMap<String, String>();
                bean.findProperties().forEach(p -> names.put(p.getInternalName(), p.getName()));
                return names;
            });
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(tools.jackson.databind.ObjectMapper.class)
    @ConditionalOnSingleCandidate(tools.jackson.databind.ObjectMapper.class)
    static class Jackson3Configuration {
        @Bean
        ArgumentConverter.Mapper mcpJackson3Mapper(tools.jackson.databind.ObjectMapper mapper) {
            return new JacksonMapper(mapper::convertValue, type -> {
                var bean = mapper._deserializationContext().introspectBeanDescriptionForCreation(mapper.constructType(type));
                var names = new HashMap<String, String>();
                bean.findProperties().forEach(p -> names.put(p.getInternalName(), p.getName()));
                return names;
            });
        }
    }

    @Bean
    McpToolCatalog mcpToolCatalog(List<McpToolProvider<?>> providers, ObjectProvider<ArgumentConverter.Mapper> mappers,
                                  McpProperties properties) {
        var mapper = mappers.getIfUnique(() -> McpJsonDefaults.getMapper()::convertValue);
        return McpToolCatalog.create(providers, properties.getToolTimeout(), mapper);
    }

    static DefaultServerTransportSecurityValidator validator(McpProperties properties) {
        return DefaultServerTransportSecurityValidator.builder()
                .allowedOrigins(properties.getAllowedOrigins()).allowedHosts(properties.getAllowedHosts()).build();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mcp.server", name = "sse-enabled", havingValue = "true", matchIfMissing = true)
    @SuppressWarnings("deprecation")
    static class SseConfiguration {
        @Bean
        HttpServletSseServerTransportProvider mcpTransportProvider(McpProperties properties, ServletContext context) {
            String events = endpoint(properties.getBaseUrl(), properties.getSseEndpoint());
            String messages = endpoint(properties.getBaseUrl(), properties.getMessageEndpoint());
            if (events.equals(messages)) {
                throw new IllegalArgumentException("MCP SSE and message paths must be distinct");
            }
            return McpSseTransportFactory.createTransportProvider(context.getContextPath(), events, messages,
                    validator(properties));
        }

        @Bean
        ServletRegistrationBean<HttpServletSseServerTransportProvider> mcpServletRegistration(
                HttpServletSseServerTransportProvider transportProvider, McpProperties properties) {
            return McpSseTransportFactory.createServletRegistration(transportProvider,
                    endpoint(properties.getBaseUrl(), properties.getSseEndpoint()),
                    endpoint(properties.getBaseUrl(), properties.getMessageEndpoint()));
        }

        // Release long-lived SSE requests before the servlet container waits for them to finish.
        @Bean
        ApplicationListener<ContextClosedEvent> mcpSseShutdown(ApplicationContext context, McpSyncServer server) {
            return event -> {
                if (event.getApplicationContext() == context) server.closeGracefully();
            };
        }

        // Building the SDK server installs the transport's request handler.
        @Lazy(false)
        @Bean(destroyMethod = "")
        McpSyncServer mcpSyncServer(HttpServletSseServerTransportProvider transportProvider,
                                    McpToolCatalog catalog, McpProperties properties) {
            var server = McpServer.sync(transportProvider)
                    .immediateExecution(true)
                    .serverInfo(properties.getName(), properties.getVersion())
                    .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build());
            for (var tool : catalog.tools()) {
                server.toolCall(McpToolCatalog.definition(tool), (exchange, request) -> McpToolCatalog.call(tool, request));
            }
            return server.build();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mcp.server", name = "http-mode", havingValue = "streamable")
    static class StreamableConfiguration {
        @Bean
        HttpServletStatelessServerTransport mcpHttpTransport(McpProperties properties) {
            return HttpServletStatelessServerTransport.builder()
                    .messageEndpoint(properties.getBaseUrl()).httpHeaderValidator(validator(properties)).build();
        }

        @Bean
        ServletRegistrationBean<HttpServletStatelessServerTransport> mcpHttpServletRegistration(
                HttpServletStatelessServerTransport transport, McpProperties properties) {
            return new ServletRegistrationBean<>(transport, properties.getBaseUrl());
        }

        @Lazy(false)
        @Bean(destroyMethod = "closeGracefully")
        McpStatelessSyncServer mcpHttpServer(HttpServletStatelessServerTransport transport,
                                             McpToolCatalog catalog, McpProperties properties) {
            var server = McpServer.sync(transport)
                    .immediateExecution(true)
                    .serverInfo(properties.getName(), properties.getVersion())
                    .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build());
            for (var tool : catalog.tools()) {
                server.toolCall(McpToolCatalog.definition(tool), (exchange, request) -> McpToolCatalog.call(tool, request));
            }
            return server.build();
        }
    }
}
