package com.jang.mcp.starter.tool;

import org.springframework.core.ResolvableType;

import java.time.Duration;

/**
 * Common interface for defining MCP tools.
 * Spring beans implementing this interface are automatically registered to the MCP server.
 * The type parameter T represents the tool's parameter type (use a Java Record).
 * For tools with no parameters, use {@code Void} as the type parameter.
 *
 * MCP 도구를 정의하기 위한 공통 인터페이스.
 * 이 인터페이스를 구현한 스프링 빈은 자동으로 MCP 서버에 등록된다.
 * 타입 파라미터 T는 도구의 파라미터 타입을 나타낸다 (Java Record 사용 권장).
 * 파라미터가 없는 도구는 {@code Void}를 타입 파라미터로 사용한다.
 *
 * @param <T> the parameter type for this tool, or {@code Void} if no parameters
 */
public interface McpToolProvider<T> {

    /**
     * Unique name of the tool. MCP clients invoke the tool using this name.
     * 
     * 도구의 고유 이름. MCP 클라이언트가 이 이름으로 도구를 호출한다.
     */
    String getName();

    /**
     * Description of the tool. The LLM reads this to determine the tool's purpose.
     * 
     * 도구에 대한 설명. LLM이 이 설명을 보고 도구의 용도를 판단한다.
     */
    String getDescription();

    /**
     * Resolves the input class from the generic declaration. Override this when
     * a proxy or a generic base class hides the concrete type at runtime.
     */
    @SuppressWarnings("unchecked")
    default Class<T> getParameterType() {
        Class<?> type = ResolvableType.forClass(getClass()).as(McpToolProvider.class).getGeneric(0).resolve();
        return type == Void.class ? null : (Class<T>) type;
    }

    /**
     * Returns the timeout duration for this tool's execution.
     * Returns null by default, which means the global timeout
     * from {@code mcp.server.tool-timeout} will be used.
     * Override this to set a per-tool timeout.
     *
     * 이 도구의 실행 타임아웃을 반환한다.
     * 기본값은 null이며, {@code mcp.server.tool-timeout} 글로벌 설정이 사용된다.
     * 도구별 타임아웃을 설정하려면 오버라이드한다.
     *
     * @return timeout duration, or null to use global default
     */
    default Duration getTimeout() {
        return null;
    }

    /**
     * Executes the tool with the typed parameter object.
     * The framework automatically converts raw JSON arguments into the specified type.
     * For tools with no parameters (Void), this method receives null.
     *
     * 타입이 지정된 파라미터 객체를 받아 도구를 실행한다.
     * 프레임워크가 JSON 인자를 지정된 타입으로 자동 변환한다.
     * 파라미터가 없는 도구(Void)는 null을 받는다.
     *
     * @param params typed parameter object, or null for parameterless tools
     * @return result string delivered to the LLM as text
     */
    String execute(T params);
}
