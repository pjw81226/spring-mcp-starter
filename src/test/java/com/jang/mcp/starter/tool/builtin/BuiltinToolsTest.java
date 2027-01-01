package com.jang.mcp.starter.tool.builtin;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class BuiltinToolsTest {

    @TempDir
    Path directory;

    @Test
    void tailPreservesUtf8AndEmptyLinesAcrossBlocks() throws Exception {
        var file = directory.resolve("app.log");
        var tool = new BackendLogMcpTool(file.toString());
        String message = "가나다".repeat(3000);
        for (String ending : new String[]{"", "\n", "\r\n"}) {
            Files.writeString(file, "ignore\r\n한글\r\n\r\n" + message + ending);
            assertEquals("한글\n\n" + message, tool.execute(new BackendLogMcpTool.Params(3)));
            assertEquals(message, tool.execute(new BackendLogMcpTool.Params(-1)));
        }
        Files.writeString(file, "");
        assertEquals("", tool.execute(null));
    }

    @Test
    void tailUsesTheDefaultAndMaximumLineCounts() throws Exception {
        var file = directory.resolve("app.log");
        Files.writeString(file, lines(1) + "\n");
        var tool = new BackendLogMcpTool(file.toString());
        assertEquals(lines(551), tool.execute(null));
        assertEquals(lines(551), tool.execute(new BackendLogMcpTool.Params(null)));
        assertEquals(lines(101), tool.execute(new BackendLogMcpTool.Params(700)));
    }

    private String lines(int first) {
        return IntStream.rangeClosed(first, 600).mapToObj(Integer::toString).collect(Collectors.joining("\n"));
    }

    @Test
    void missingLogIsAnExecutionFailure() {
        var tool = new BackendLogMcpTool(directory.resolve("missing.log").toString());
        assertThrows(RuntimeException.class, () -> tool.execute(null));
    }

    @Test
    void apiToolReadsAnExistingDocumentAndRejectsUnusableResponses() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String json = "{\"title\":\"테스트\"}";
        server.createContext("/spec", exchange -> {
            try (exchange) {
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.createContext("/empty", exchange -> {
            try (exchange) { exchange.sendResponseHeaders(204, -1); }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertEquals(json, new ApiSpecMcpTool(base + "/spec").execute(null));
            assertThrows(RuntimeException.class, () -> new ApiSpecMcpTool(base + "/empty").execute(null));
            assertThrows(RuntimeException.class, () -> new ApiSpecMcpTool(base + "/missing").execute(null));
        } finally {
            server.stop(0);
        }
    }
}
