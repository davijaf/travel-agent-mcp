package dev.demo.support;

import io.modelcontextprotocol.modern.client.transport.McpHttpRequestCustomizer;

import org.springframework.ai.mcp.ToolContextToMcpMetaConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class SupportAgentApplication {

	public static void main(String[] args) {
		SpringApplication.run(SupportAgentApplication.class, args);
	}

	// Every request to the MCP server carries the bearer token
	@Bean
	McpHttpRequestCustomizer bearerToken(@Value("${booking.mcp.token}") String token) {
		return McpHttpRequestCustomizer.fromSync(
				(request, headers, context) -> headers.set("Authorization", "Bearer " + token));
	}

	// The agent run context is local state: do not ship it to the MCP server as request metadata
	@Bean
	ToolContextToMcpMetaConverter noAgentContextInMcpMeta() {
		return ToolContextToMcpMetaConverter.noOp();
	}

}
