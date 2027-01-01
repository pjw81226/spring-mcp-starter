# Spring Boot MCP Starter

[English](README.md) | **한국어** | [MIT 라이선스](LICENSE)

기존 **Spring MVC 앱**에 MCP 서버를 붙이는 스타터입니다. Spring 빈으로 등록한 도구를 MCP 클라이언트에서 호출할 수 있습니다. [공식 MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk)를 사용하며 Spring AI나 모델 API 키는 필요 없습니다. Java 17 이상, Spring Boot 3.3 이상과 4.x의 서블릿 앱에서 쓸 수 있습니다.

[v0.1.0 릴리스](https://github.com/pjw81226/spring-mcp-starter/releases/tag/v0.1.0) | [JitPack](https://jitpack.io/#pjw81226/spring-mcp-starter/v0.1.0)

## 로컬 예제

저장소 루트에서 [echo 예제](example/src/main/java/example/Application.java)를 실행합니다. Gradle이 현재 소스를 함께 빌드하므로 별도로 설치할 필요가 없습니다. 예제는 `127.0.0.1`에서만 요청을 받고 HTTP와 SSE를 모두 지원합니다.

```sh
./gradlew -p example run
```

다른 터미널에서 아래 명령으로 HTTP 엔드포인트에 요청을 보냅니다.

```sh
curl -fsS http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -H 'MCP-Protocol-Version: 2025-11-25' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"echo","arguments":{"text":"hello"}}}'
```

응답의 `result.content[0].text`에 `hello`가 들어 있으면 도구가 정상적으로 실행된 것입니다. MCP 클라이언트의 연결 방식이 Streamable HTTP라면 `http://127.0.0.1:8080/mcp`, SSE라면 `http://127.0.0.1:8080/mcp/sse`를 입력합니다.

## 기존 Spring MVC 앱에 설치

앱에서 쓰는 Spring Boot BOM과 웹 스타터는 그대로 둡니다. Gradle을 쓴다면 저장소 목록에 JitPack을 추가하고 아래 의존성을 넣습니다.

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

Maven에서는 `pom.xml`의 `repositories`와 `dependencies`에 아래 항목을 추가합니다.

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

기본 구성은 SDK의 Jackson 2 어댑터를 사용합니다. Boot 3과 4 모두 `jackson-annotations` 버전을 직접 지정할 필요가 없습니다. **Boot 4에서 Jackson 3만 쓰려면** 위의 Gradle 의존성 블록을 아래 내용으로 대체합니다. Maven에서는 같은 모듈을 제외하고 Jackson 3 어댑터를 `runtime` 범위로 추가합니다. SDK의 JSON 어댑터는 하나만 사용합니다.

```groovy
dependencies {
    implementation('com.github.pjw81226:spring-mcp-starter:v0.1.0') {
        exclude group: 'io.modelcontextprotocol.sdk', module: 'mcp-json-jackson2'
    }
    runtimeOnly 'io.modelcontextprotocol.sdk:mcp-json-jackson3:2.2.1'
}
```

### 로컬 저장소 설치

JitPack을 쓸 수 없으면 [릴리스](https://github.com/pjw81226/spring-mcp-starter/releases/tag/v0.1.0)에서 `spring-mcp-starter-0.1.0-maven.zip`을 받아 앱 루트에 풉니다. Gradle의 `repositories`에 `maven { url = uri('maven') }`을 추가하고 `implementation 'com.jang.mcp:spring-automcp-library:0.1.0'`을 사용합니다. ZIP에는 스타터가 들어 있으며 SDK 의존성은 Maven Central에서 받습니다.

## 도구 정의

`McpToolProvider<T>`를 구현한 클래스를 Spring 빈으로 등록합니다. 스타터가 제네릭 타입에서 입력 레코드를 찾아 JSON 스키마를 생성하고, SDK가 호출 전에 입력값을 검사합니다. 앱에 Jackson 매퍼가 하나 있으면 스키마의 필드 이름에도 매퍼의 설정을 적용합니다.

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

- 인자가 없으면 `McpToolProvider<Void>`를 사용합니다. 이때 `execute`는 `null`을 받습니다.
- `@McpParameter`를 붙인 필드는 기본적으로 필수입니다. 선택 항목이면 `required = false`로 지정합니다. 어노테이션이 없는 필드도 선택 항목입니다. 선택 항목인 숫자는 `int` 대신 `Integer`처럼 `null`을 받을 수 있는 타입을 사용합니다.
- 중첩 레코드와 enum을 지원합니다. 배열, 리스트, 맵의 원소 타입도 검사합니다. 제네릭 타입을 추론할 수 없으면 `getParameterType()`을 직접 구현합니다. 도구 이름이 중복되거나 형식에 맞지 않으면 앱 시작 시 오류가 납니다.
- 도구별 제한 시간은 `getTimeout()`에서 양수인 `Duration`을 반환해 지정합니다. 시간이 지나면 클라이언트에 `isError: true`를 반환하고 실행 중인 스레드에 인터럽트를 보냅니다. 인터럽트를 무시하는 코드는 계속 실행될 수 있으므로 외부 API나 DB에도 타임아웃을 설정하세요.

## 연결 방식

기본 설정에서는 **기존 SSE만 켜집니다.** HTTP만 쓰려면 앱의 `application.yml`에 아래 내용을 넣습니다. SSE도 함께 쓰려면 `sse-enabled: false` 줄을 뺍니다.

```yaml
mcp:
  server:
    name: my-app
    http-mode: streamable
    sse-enabled: false
```

| 클라이언트 규격 | 설정 | 기본 경로와 동작 |
|---|---|---|
| [HTTP+SSE, 2024-11-05](https://modelcontextprotocol.io/specification/2024-11-05/basic/transports) | `sse-enabled: true` | `GET /mcp/sse`로 연결하면 서버가 `POST /mcp/message?sessionId=…` 주소를 알려 줍니다. 응답은 SSE 연결로 받습니다. |
| [Streamable HTTP, 2025-03-26부터 2025-11-25까지](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) | `http-mode: streamable` | `POST /mcp`에서 `initialize`를 처리하고 JSON으로 응답합니다. 서버에 세션을 저장하지 않으며 재연결 시 이벤트 재전송과 GET 스트림은 지원하지 않습니다. |
| [Streamable HTTP, 2026-07-28](https://modelcontextprotocol.io/specification/2026-07-28/basic/transports/streamable-http) | `http-mode: modern` | `POST /mcp`에서 `server/discover`를 처리합니다. 각 요청에 메타데이터와 그에 맞는 프로토콜 헤더가 필요합니다. |

두 HTTP 방식은 같은 경로를 쓰므로 클라이언트 규격에 맞춰 하나만 선택합니다. 앱에 서블릿 컨텍스트 경로가 있으면 모든 경로 앞에 붙습니다.

## 설정 항목

모든 설정은 `mcp.server` 아래에 둡니다.

| 항목 | 기본값 | 설명 |
|---|---|---|
| `enabled` | `true` | 서블릿 앱에서 MCP 서버 사용 여부 |
| `name`, `version` | `spring-mcp-server`, `1.0.0` | 클라이언트에 알릴 서버 이름과 버전 |
| `http-mode` | `disabled` | `disabled`, `streamable`, `modern` 중 하나 |
| `sse-enabled` | `true` | 기존 SSE 경로 두 개의 사용 여부 |
| `base-url` | `/mcp` | HTTP 요청 경로이자 SSE 경로 앞에 붙는 공통 경로 |
| `sse-endpoint`, `message-endpoint` | `/sse`, `/message` | 공통 경로 뒤에 붙일 값. `/mcp/message`처럼 공통 경로를 포함해도 됩니다. |
| `tool-timeout` | `30s` | 도구 실행 제한 시간 |
| `allowed-origins` | `[]` | 허용할 Origin 목록. 예를 들어 `https://app.example.com`을 넣습니다. 목록에 없는 Origin에는 HTTP 403을 반환하며 Origin 헤더가 없는 요청은 허용합니다. |
| `allowed-hosts` | `[]` | 포트를 포함한 Host 허용 목록. 비어 있으면 Host 검사를 생략합니다. |
| `log-file-path` | 미설정 | 기존 UTF-8 로그 파일을 지정하면 `read_backend_log`를 등록합니다. 마지막 50줄을 기본으로 읽고 최대 500줄까지 반환합니다. |
| `api-docs-url` | 미설정 | 기존 OpenAPI 문서의 HTTP(S) 주소를 지정하면 `get_api_spec`을 등록합니다. Springdoc 의존성은 필요 없습니다. |

**인증과 권한 검사는 앱에서 설정해야 합니다.** 외부에 공개하기 전에 활성화한 MCP 경로를 모두 보호하세요. Origin과 Host 검사만으로는 사용자를 인증할 수 없으며 CORS도 별도 설정이 필요합니다. 로그 원문을 볼 권한이 있는 사용자에게만 로그 도구를 열어 주세요.

## 런타임 의존성 비교

같은 Spring Boot BOM을 쓰는 기본 MVC 앱에 두 스타터를 하나씩 설치해 비교했습니다. 스타터 자체를 포함해 런타임에 추가되는 JAR 개수와 파일 크기의 합을 쟀습니다. 1MB는 1,000,000바이트이며 메모리 사용량과 기동 시간은 측정하지 않았습니다.

| 비교 환경 | 이 스타터 | Spring AI MCP WebMVC 스타터 |
|---|---|---|
| Boot 3.5.16 | 9개, 3.86MB | 1.1.8 기준 34개, 10.43MB |
| Boot 4.2.1 | Jackson 3 전용 9개, 4.21MB / 기본 구성 10개, 6.22MB | 2.1.1 기준 32개, 11.94MB |

[비교 코드](example/compare.gradle)는 그룹과 아티팩트 이름을 기준으로 기존 MVC 앱에 있는 모듈을 제외합니다. Spring AI는 비교할 때만 내려받습니다. 이 스타터는 서블릿 앱에서 문자열을 반환하는 도구를 제공하는 데 초점을 맞췄습니다.

```sh
./gradlew -p example compareRuntime -PbootVersion=3.5.16
./gradlew -p example compareRuntime -PbootVersion=4.2.1
```

## 로컬 테스트

테스트는 로컬에서 임베디드 서블릿 컨테이너를 띄워 HTTP로 도구를 호출합니다. 기본 테스트 환경은 Boot 3.3.0입니다.

```sh
./gradlew check
./gradlew test -PtestBootVersion=4.2.1
./gradlew test -PtestBootVersion=4.2.1 -PtestJackson3
```
