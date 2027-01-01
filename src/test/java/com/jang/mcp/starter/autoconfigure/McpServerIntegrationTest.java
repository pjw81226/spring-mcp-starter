package com.jang.mcp.starter.autoconfigure;

import com.jang.mcp.starter.annotation.McpParameter;
import com.jang.mcp.starter.tool.McpToolProvider;
import com.jang.mcp.starter.util.ArgumentConverter;
import io.modelcontextprotocol.server.McpSyncServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class McpServerIntegrationTest {
    private final HttpClient client = HttpClient.newHttpClient();
    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"%s",
             "capabilities":{},"clientInfo":{"name":"integration-test","version":"1"}}}
            """;
    private static final String READY = """
            {"jsonrpc":"2.0","method":"notifications/initialized"}
            """;
    private static final String LIST = """
            {"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
            """;
    private static final String CALL = """
            {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{\"name\":\"echo\","arguments":{\"text\":\"안녕\"}}}
            """;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @RestController
    static class App {
        @GetMapping("/mcp/status")
        String status() { return "mvc"; }

        @Bean
        McpToolProvider<Input> echo() {
            return new McpToolProvider<>() {
                public String getName() { return "echo"; }
                public String getDescription() { return "Echo a value"; }
                public String execute(Input input) { return "echo-" + input.text(); }
            };
        }
    }

    public record Input(@McpParameter(description = "Message") String text) {}

    @EnableAutoConfiguration
    static class EmptyApp {}

    private ConfigurableApplicationContext start(String... args) {
        return start(App.class, args);
    }

    private ConfigurableApplicationContext start(Class<?> type, String... args) {
        var app = new SpringApplication(type);
        app.setDefaultProperties(java.util.Map.of(
                "server.address", "127.0.0.1", "server.port", "0",
                "spring.main.banner-mode", "off",
                "logging.level.root", "WARN"));
        return app.run(args);
    }

    private URI address(ConfigurableApplicationContext context) {
        return URI.create("http://127.0.0.1:" + context.getEnvironment().getRequiredProperty("local.server.port"));
    }

    private HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
                .header("Accept", "text/event-stream, application/json");
    }

    private HttpRequest.Builder post(URI uri, String body) {
        return request(uri).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

    private static String data(BufferedReader stream) throws IOException {
        String line;
        while ((line = stream.readLine()) != null) {
            if (line.startsWith("data:")) return line.substring(5).stripLeading();
        }
        throw new AssertionError("SSE stream ended before the next event");
    }

    @Test
    void blankOptionalSettingsLeaveTheBuiltinsDisabled() {
        try (var context = start("--mcp.server.api-docs-url=", "--mcp.server.log-file-path=  ")) {
            assertFalse(context.containsBean("apiSpecMcpTool"));
            assertFalse(context.containsBean("backendLogMcpTool"));
        }
    }

    @Test
    void yamlBindsTheApiSpecToolAndTimeout(@TempDir Path directory) throws Exception {
        Path config = directory.resolve("application.yml");
        Files.writeString(config, """
                mcp:
                  server:
                    http-mode: streamable
                    api-docs-url: http://127.0.0.1/docs
                    tool-timeout: 2s
                """);
        try (var context = start("--spring.config.location=" + config.toUri())) {
            assertEquals(Duration.ofSeconds(2), context.getBean(McpProperties.class).getToolTimeout());
            assertTrue(context.containsBean("apiSpecMcpTool"));
            assertTrue(send(post(address(context).resolve("/mcp"), LIST)).body().contains("get_api_spec"));
        }
    }

    @Test
    void lazyInitializationStillConnectsTheHandlersBeforeTheFirstRequest() throws Exception {
        try (var context = start("--spring.main.lazy-initialization=true", "--mcp.server.http-mode=streamable")) {
            var result = send(post(address(context).resolve("/mcp"), CALL));
            assertTrue(result.body().contains("echo-안녕"), result.body());
            verifySse(context, "/mcp/sse", "/mcp/message");
        }
    }

    @EnableAutoConfiguration
    static class NamingApp {
        @Bean
        McpToolProvider<NamedInput> lookup() {
            return new McpToolProvider<>() {
                public String getName() { return "lookup"; }
                public String getDescription() { return "Read a reference"; }
                public String execute(NamedInput input) { return "ref-" + input.orderId(); }
            };
        }
    }

    public record NamedInput(@McpParameter(description = "Order") String orderId) {}

    @Test
    void advertisedInputMatchesTheHostJacksonNamingStrategy() throws Exception {
        try (var context = start(NamingApp.class, "--mcp.server.http-mode=streamable",
                "--spring.jackson.property-naming-strategy=SNAKE_CASE")) {
            var endpoint = address(context).resolve("/mcp");
            var listing = send(post(endpoint, LIST));
            assertTrue(listing.body().contains("\"order_id\""), listing.body());
            var result = send(post(endpoint, """
                    {"jsonrpc":"2.0","id":1,"method":"tools/call",
                     "params":{"name":"lookup","arguments":{"order_id":"123"}}}
                    """));
            assertTrue(result.body().contains("ref-123"), result.body());
        }
    }

    @Test
    void defaultSse() throws Exception {
        try (var context = start()) {
            assertFalse(context.containsBean("backendLogMcpTool"));
            assertFalse(context.containsBean("apiSpecMcpTool"));
            assertEquals(1, context.getBeansOfType(ArgumentConverter.Mapper.class).size());
            var base = address(context);
            var mvc = client.send(HttpRequest.newBuilder(base.resolve("/mcp/status")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals("mvc", mvc.body());
            assertEquals(403, client.send(request(base.resolve("/mcp/sse"))
                    .header("Origin", "https://untrusted.example").GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            verifySse(context, "/mcp/sse", "/mcp/message");
        }
    }

    @Test
    void sseWithContextPathAndCustomPaths() throws Exception {
        try (var context = start("--server.servlet.context-path=/app", "--mcp.server.base-url=/rpc",
                "--mcp.server.sse-endpoint=/connect", "--mcp.server.message-endpoint=/rpc/send")) {
            verifySse(context, "/app/rpc/connect", "/app/rpc/send");
        }
    }

    @Test
    void noToolsStartsWithAnEmptyCatalog() {
        try (var context = start(EmptyApp.class)) {
            assertTrue(context.getBean(McpSyncServer.class).listTools().isEmpty());
            assertFalse(context.containsBean("mcpHttpServletRegistration"));
            assertFalse(context.containsBean("mcpModernServletRegistration"));
        }
    }

    @Test
    void nonWebHostsSkipMcp() {
        var app = new SpringApplication(App.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run("--spring.main.banner-mode=off", "--logging.level.root=WARN")) {
            assertFalse(context.containsBean("mcpToolCatalog"));
            assertFalse(context.containsBean("mcpServletRegistration"));
        }
    }

    @Test
    void disabledServerRegistersNoServletOrTools() {
        try (var context = start("--mcp.server.enabled=false", "--mcp.server.log-file-path=unused")) {
            assertFalse(context.containsBean("mcpServletRegistration"));
            assertFalse(context.containsBean("backendLogMcpTool"));
            assertTrue(context.getBeansOfType(McpSyncServer.class).isEmpty());
        }
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void streamableHttpSupportsInitializeListAndCallAlongsideSse() throws Exception {
        try (var context = start("--mcp.server.http-mode=streamable", "--mcp.server.allowed-origins=https://app.example")) {
            var uri = address(context).resolve("/mcp");
            var init = send(post(uri, INITIALIZE.formatted("2025-11-25")).header("Origin", "https://app.example"));
            assertEquals(200, init.statusCode(), init.body());
            assertTrue(init.body().contains("\"protocolVersion\":\"2025-11-25\""));
            assertTrue(init.headers().firstValue("Mcp-Session-Id").isEmpty());
            assertEquals(202, send(post(uri, READY)).statusCode());
            assertTrue(send(post(uri, LIST)).body().contains("\"name\":\"echo\""));
            assertTrue(send(post(uri, CALL)).body().contains("echo-안녕"));
            assertEquals(405, send(request(uri).GET()).statusCode());
            assertEquals(403, send(post(uri, CALL).header("Origin", "https://untrusted.example")).statusCode());
            verifySse(context, "/mcp/sse", "/mcp/message");
        }
    }

    @Test
    void httpOnlyUsesTheConfiguredBaseAndValidatesArguments() throws Exception {
        try (var context = start("--mcp.server.http-mode=streamable", "--mcp.server.sse-enabled=false",
                "--mcp.server.base-url=/tools", "--server.servlet.context-path=/api")) {
            var uri = address(context).resolve("/api/tools");
            assertEquals(404, send(request(uri.resolve("/api/tools/sse")).GET()).statusCode());
            assertTrue(send(post(uri, CALL)).body().contains("echo-안녕"));
            var invalid = send(post(uri, CALL.replace("\"text\":\"안녕\"", "")));
            assertEquals(200, invalid.statusCode(), invalid.body());
            assertTrue(invalid.body().contains("\"isError\":true"), invalid.body());
            assertFalse(invalid.body().contains("echo-null"));
        }
    }

    @Test
    void optionalLogToolAcceptsOmittedArgumentsAndReportsIoErrors(@TempDir Path directory) throws Exception {
        var log = directory.resolve("test.log");
        try (var context = start("--mcp.server.http-mode=streamable", "--mcp.server.log-file-path=" + log)) {
            var uri = address(context).resolve("/mcp");
            var call = """
                    {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"read_backend_log"}}
                    """;
            var error = send(post(uri, call));
            assertTrue(error.body().contains("\"isError\":true"), error.body());
            assertFalse(error.body().contains(directory.toString()));
            Files.writeString(log, "log-entry\n");
            var success = send(post(uri, call));
            assertTrue(success.body().contains("log-entry"), success.body());
        }
    }

    private HttpRequest.Builder modern(URI uri, String method, String params) {
        String body = """
                {"jsonrpc":"2.0","id":1,"method":"%s","params":{
                  "_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28",
                           "io.modelcontextprotocol/clientCapabilities":{}}%s}}
                """.formatted(method, params);
        return post(uri, body).header("Mcp-Method", method).header("MCP-Protocol-Version", "2026-07-28");
    }

    @Test
    void modernHttpUsesDiscoveryAndChecksMirroredHeaders() throws Exception {
        try (var context = start("--mcp.server.http-mode=modern", "--mcp.server.sse-enabled=false")) {
            var uri = address(context).resolve("/mcp");
            var discovery = send(modern(uri, "server/discover", ""));
            assertEquals(200, discovery.statusCode(), discovery.body());
            assertTrue(discovery.body().contains("spring-mcp-server"));
            assertTrue(discovery.body().contains("2026-07-28"));
            var list = send(modern(uri, "tools/list", ""));
            assertTrue(list.body().contains("\"name\":\"echo\""), list.body());
            var args = ",\"name\":\"echo\",\"arguments\":{\"text\":\"hello\"}";
            var result = send(modern(uri, "tools/call", args).header("Mcp-Name", "echo"));
            assertEquals(200, result.statusCode(), result.body());
            assertTrue(result.body().contains("echo-hello"), result.body());
            assertEquals(400, send(modern(uri, "tools/call", args).header("Mcp-Name", "different")).statusCode());
            assertEquals(403, send(modern(uri, "tools/list", "").header("Origin", "https://untrusted.example")).statusCode());
        }
    }

    private void verifySse(ConfigurableApplicationContext context, String events, String messages) throws Exception {
        URI base = address(context);
        var response = client.send(request(base.resolve(events)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var stream = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            assertEquals(200, response.statusCode());
            var endpoint = base.resolve(data(stream));
            assertEquals(messages, endpoint.getPath());
            assertTrue(endpoint.getQuery().startsWith("sessionId="));
            for (String body : new String[]{ INITIALIZE.formatted("2024-11-05"), READY, LIST, CALL }) {
                var result = client.send(post(endpoint, body).build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, result.statusCode(), result.body());
            }
            assertTrue(data(stream).contains("spring-mcp-server"));
            assertTrue(data(stream).contains("\"name\":\"echo\""));
            assertTrue(data(stream).contains("echo-안녕"));
            context.close();
            assertTrue(stream.lines().allMatch(String::isBlank));
        }
    }
}
