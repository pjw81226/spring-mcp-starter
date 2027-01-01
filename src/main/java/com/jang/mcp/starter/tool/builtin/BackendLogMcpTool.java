package com.jang.mcp.starter.tool.builtin;

import com.jang.mcp.starter.annotation.McpParameter;
import com.jang.mcp.starter.tool.McpToolProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

/** Reads only the requested tail of a configured UTF-8 log file. */
public class BackendLogMcpTool implements McpToolProvider<BackendLogMcpTool.Params> {

    private static final int DEFAULT_LINES = 50;
    private static final int MAX_LINES = 500;
    private final Path file;

    public BackendLogMcpTool(String logFilePath) {
        this.file = Path.of(logFilePath);
    }

    public record Params(
            @McpParameter(description = "Number of lines to read (default: 50, max: 500)", required = false)
            Integer lines
    ) {}

    @Override
    public String getName() {
        return "read_backend_log";
    }

    @Override
    public String getDescription() {
        return "Reads the last N lines from the application log file.";
    }

    @Override
    public Class<Params> getParameterType() {
        return Params.class;
    }

    @Override
    public String execute(Params params) {
        int requested = params == null || params.lines() == null ? DEFAULT_LINES : params.lines();
        int lines = Math.min(Math.max(requested, 1), MAX_LINES);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("No regular log file is configured");
        }
        try (var log = new RandomAccessFile(file.toFile(), "r")) {
            log.seek(tailStart(log, lines));
            try (var reader = new BufferedReader(Channels.newReader(log.getChannel(), StandardCharsets.UTF_8))) {
                return reader.lines().limit(lines).collect(Collectors.joining("\n"));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read application log", e);
        }
    }

    // CR and LF are single bytes in UTF-8. Decode only after locating a complete line.
    private static long tailStart(RandomAccessFile log, int lines) throws IOException {
        long size = log.length();
        long end = size;
        byte[] block = new byte[8192];
        boolean followedByLf = false;
        while (end > 0) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Log read interrupted");
            }
            int length = (int) Math.min(end, block.length);
            end -= length;
            log.seek(end);
            log.readFully(block, 0, length);
            for (int i = length - 1; i >= 0; i--) {
                boolean separator = block[i] == '\n' || (block[i] == '\r' && !followedByLf);
                followedByLf = block[i] == '\n';
                long start = end + i + 1;
                if (separator && start < size && --lines == 0) return start;
            }
        }
        return 0;
    }
}
