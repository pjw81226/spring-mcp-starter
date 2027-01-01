package com.jang.mcp.starter.tool.builtin;

import com.jang.mcp.starter.tool.McpToolProvider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/** Fetches an existing OpenAPI document from the URL configured by the application. */
public class ApiSpecMcpTool implements McpToolProvider<Void> {

    private final HttpClient client = HttpClient.newHttpClient();
    private final HttpRequest request;

    public ApiSpecMcpTool(String apiDocsUrl) {
        this.request = HttpRequest.newBuilder(URI.create(apiDocsUrl))
                .header("Accept", "application/json").GET().build();
    }

    @Override
    public String getName() {
        return "get_api_spec";
    }

    @Override
    public String getDescription() {
        return "Fetches the OpenAPI specification of the host application in JSON format.";
    }

    @Override
    public String execute(Void params) {
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2 || response.body().isBlank()) {
                throw new IllegalStateException("No API document returned (HTTP " + response.statusCode() + ")");
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("API document request interrupted", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to fetch API document", e);
        }
    }
}
