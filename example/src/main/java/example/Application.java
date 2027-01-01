package example;

import com.jang.mcp.starter.annotation.McpParameter;
import com.jang.mcp.starter.tool.McpToolProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Component;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}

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
