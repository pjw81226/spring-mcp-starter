# Spring Boot MCP Starter

**English** | [한국어](README.ko.md) | [MIT license](LICENSE)

Expose Spring beans as MCP tools in an existing **Spring MVC** application. The starter uses the [official MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) without Spring AI, model clients or a model API key. It requires Java 17+ and a servlet application running Spring Boot 3.3 or later, including Boot 4.

[v0.1.0 release](https://github.com/pjw81226/spring-mcp-starter/releases/tag/v0.1.0) | [JitPack](https://jitpack.io/#pjw81226/spring-mcp-starter/v0.1.0)

## Local example

Run the [echo application](example/src/main/java/example/Application.java) from this checkout. The Gradle composite build uses the local starter source. The example binds to `127.0.0.1` and enables both HTTP and SSE.

```sh
./gradlew -p example run
```

In another terminal, send a single request to the stateless HTTP endpoint.

```sh
curl -fsS http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -H 'MCP-Protocol-Version: 2025-11-25' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"echo","arguments":{"text":"hello"}}}'
```

The response contains `hello` in `result.content[0].text`. Point a Streamable HTTP client at `http://127.0.0.1:8080/mcp` or an SSE client at `http://127.0.0.1:8080/mcp/sse`.

## Installation in a Spring MVC app

Keep the application's existing Spring Boot BOM and web starter. For Gradle, add JitPack to the repository list and declare the starter.

```groovy
repositories {
    mavenCentral()
    maven {
        url = uri('https://jitpack.io')
        content { includeGroup 'com.github.pjw81226' }
    }
}

dependencies {
    implementation 'com.github.pjw81226:spring-mcp-starter:v0.1.0'
}
```

For Maven, add the repository and dependency to the corresponding sections of `pom.xml`.

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>com.github.pjw81226</groupId>
        <artifactId>spring-mcp-starter</artifactId>
        <version>v0.1.0</version>
    </dependency>
</dependencies>
```

The default SDK adapter uses Jackson 2 and works on both Boot generations without overriding `jackson-annotations`. **For a smaller Boot 4 classpath**, use the following Gradle block in place of the one above. It reuses Boot 4's Jackson 3. For Maven, apply the same exclusion and declare the replacement with runtime scope. Keep exactly one SDK JSON adapter.

```groovy
dependencies {
    implementation('com.github.pjw81226:spring-mcp-starter:v0.1.0') {
        exclude group: 'io.modelcontextprotocol.sdk', module: 'mcp-json-jackson2'
    }
    runtimeOnly 'io.modelcontextprotocol.sdk:mcp-json-jackson3:2.2.1'
}
```

### Local repository

If JitPack is unavailable, extract `spring-mcp-starter-0.1.0-maven.zip` from the [release](https://github.com/pjw81226/spring-mcp-starter/releases/tag/v0.1.0) into the app root. Add `maven { url = uri('maven') }` to Gradle's `repositories` and use `implementation 'com.jang.mcp:spring-automcp-library:0.1.0'`. The ZIP contains the starter. Gradle downloads the SDK dependencies from Maven Central.

## Tool definition

Register a Spring bean implementing `McpToolProvider<T>`. The starter infers the input record and generates a JSON Schema. The SDK validates requests before invoking the tool. When the app provides a single Jackson mapper, the schema follows its property names.

```java
import com.jang.mcp.starter.annotation.McpParameter;
import com.jang.mcp.starter.tool.McpToolProvider;
import org.springframework.stereotype.Component;

@Component
class EchoTool implements McpToolProvider<EchoTool.Input> {
    public record Input(@McpParameter(description = "Text to repeat") String text) {}

    @Override
    public String getName() { return "echo"; }

    @Override
    public String getDescription() { return "Repeat the supplied text."; }

    @Override
    public String execute(Input input) { return input.text(); }
}
```

- Use `McpToolProvider<Void>` for a tool without arguments. Its `execute` method receives `null`.
- An annotated field is required unless `required = false`. Unannotated fields are optional. Use boxed types for optional numbers. The schema supports nested records, enums, arrays, lists and maps.
- Override `getParameterType()` if the generic type cannot be resolved. Duplicate or invalid tool names prevent startup.
- Override `getTimeout()` to return a positive `Duration` for one tool. A timeout returns `isError: true` and requests interruption. Code that ignores interruptions can keep running. Set timeouts on downstream I/O as well.

## Transport selection

A starter installation enables **legacy SSE only** by default. For HTTP only, set these properties in `application.yml`. Omit `sse-enabled: false` to keep both endpoints.

```yaml
mcp:
  server:
    name: my-app
    http-mode: streamable
    sse-enabled: false
```

| Client protocol | Configuration | Default path and behavior |
|---|---|---|
| [HTTP+SSE, 2024-11-05](https://modelcontextprotocol.io/specification/2024-11-05/basic/transports) | `sse-enabled: true` | `GET /mcp/sse` announces `POST /mcp/message?sessionId=…`. Responses arrive on the SSE connection. |
| [Streamable HTTP, 2025-03-26 through 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) | `http-mode: streamable` | `POST /mcp` supports `initialize` and JSON responses. No server session, replay or persistent GET stream. |
| [Streamable HTTP, 2026-07-28](https://modelcontextprotocol.io/specification/2026-07-28/basic/transports/streamable-http) | `http-mode: modern` | `POST /mcp` supports `server/discover` and requires per-request metadata and matching protocol headers. |

Choose the HTTP mode your client supports. Both HTTP modes use the same path, so only one can be enabled at a time. All paths include the application's servlet context path, if configured.

## Configuration

All keys use the `mcp.server` prefix.

| Key | Default | Purpose |
|---|---|---|
| `enabled` | `true` | Enable the starter in servlet applications |
| `name`, `version` | `spring-mcp-server`, `1.0.0` | Server identity reported to clients |
| `http-mode` | `disabled` | `disabled`, `streamable` or `modern` |
| `sse-enabled` | `true` | Enable the two legacy SSE paths |
| `base-url` | `/mcp` | HTTP endpoint and prefix for SSE paths |
| `sse-endpoint`, `message-endpoint` | `/sse`, `/message` | Suffixes under the base path. Already prefixed paths such as `/mcp/message` also work. |
| `tool-timeout` | `30s` | Global tool execution deadline |
| `allowed-origins` | `[]` | Allowlisted origins such as `https://app.example.com`. An unlisted Origin receives HTTP 403. Clients without Origin are accepted. |
| `allowed-hosts` | `[]` | Optional Host allowlist, including the port. An empty list skips Host checks. |
| `log-file-path` | unset | Enable `read_backend_log` on an existing UTF-8 file. Returns the last 50 lines by default, up to 500. |
| `api-docs-url` | unset | Enable `get_api_spec` for an existing HTTP(S) OpenAPI document. No Springdoc dependency is required. |

**Access control belongs to the host application.** Require authentication and authorization for every enabled MCP path before exposing it to other users. Origin and Host checks do not authenticate clients or configure CORS. Keep log access disabled unless callers can read raw application logs.

## Runtime dependencies

Additional runtime JARs over a bare MVC app with the same enforced Boot BOM. The starter JAR is included. Sizes use decimal MB and measure files on disk, not memory usage or startup time.

| MVC host | This starter | Spring AI MCP WebMVC starter |
|---|---|---|
| Boot 3.5.16 | 9 JARs, 3.86 MB | 1.1.8 — 34 JARs, 10.43 MB |
| Boot 4.2.1 | 9 JARs, 4.21 MB with Jackson 3. Default installation uses 10 JARs, 6.22 MB. | 2.1.1 — 32 JARs, 11.94 MB |

The [comparison task](example/compare.gradle) subtracts modules already present in the MVC app by group and artifact. Only the comparison resolves the Spring AI reference dependencies. Spring AI provides a broader feature set. This starter focuses on servlet-based tools with text results.

```sh
./gradlew -p example compareRuntime -PbootVersion=3.5.16
./gradlew -p example compareRuntime -PbootVersion=4.2.1
```

## Local tests

The suite starts embedded servlet containers on loopback and exercises the actual HTTP endpoints. The default test host is Boot 3.3.0.

```sh
./gradlew check
./gradlew test -PtestBootVersion=4.2.1
./gradlew test -PtestBootVersion=4.2.1 -PtestJackson3
```
