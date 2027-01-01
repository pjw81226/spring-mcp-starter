package com.jang.mcp.starter.controller;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletSseServerTransportProvider;
import io.modelcontextprotocol.server.transport.ServerHttpHeaderValidator;
import org.springframework.boot.web.servlet.ServletRegistrationBean;

/** Creates the legacy HTTP+SSE transport for clients using MCP 2024-11-05. */
@SuppressWarnings("deprecation")
public final class McpSseTransportFactory {

    public static final String DEFAULT_SSE_ENDPOINT = "/sse";
    public static final String DEFAULT_MESSAGE_ENDPOINT = "/message";
    public static final String DEFAULT_BASE_URL = "/mcp";

    private McpSseTransportFactory() {
    }

    public static HttpServletSseServerTransportProvider createTransportProvider(
            String baseUrl, String sseEndpoint, String messageEndpoint) {
        return createTransportProvider("", endpoint(baseUrl, sseEndpoint), endpoint(baseUrl, messageEndpoint),
                DefaultServerTransportSecurityValidator.builder().build());
    }

    public static HttpServletSseServerTransportProvider createTransportProvider(
            String contextPath, String events, String messages, ServerHttpHeaderValidator validator) {
        // The SDK concatenates baseUrl and messageEndpoint in the initial SSE event.
        return HttpServletSseServerTransportProvider.builder()
                .baseUrl(contextPath)
                .sseEndpoint(events)
                .messageEndpoint(messages)
                .httpHeaderValidator(validator)
                .build();
    }

    /** Accept both a suffix and a path already prefixed with the servlet base. */
    public static String endpoint(String baseUrl, String path) {
        return path.startsWith(baseUrl + "/") ? path : baseUrl + path;
    }

    public static ServletRegistrationBean<HttpServletSseServerTransportProvider> createServletRegistration(
            HttpServletSseServerTransportProvider transportProvider, String baseUrl) {
        return createServletRegistration(transportProvider, baseUrl + "/*", null);
    }

    public static ServletRegistrationBean<HttpServletSseServerTransportProvider> createServletRegistration(
            HttpServletSseServerTransportProvider transportProvider, String events, String messages) {
        var registration = new ServletRegistrationBean<>(transportProvider, events);
        if (messages != null) registration.addUrlMappings(messages);
        registration.setName("mcpSseTransport");
        registration.setAsyncSupported(true);
        return registration;
    }
}
