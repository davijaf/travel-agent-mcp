package dev.demo.support;

import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * The Java side of the MCP connection: the graph calls the booking server through it,
 * without asking the model.
 */
@Component
class BookingClient {

	private final McpSyncClient mcp;

	private final JsonMapper json;

	BookingClient(List<McpSyncClient> clients, JsonMapper json) {
		this.mcp = clients.get(0);
		this.json = json;
	}

	Booking getBooking(String number, String lastName) {
		return json.readValue(call("getBooking", number, lastName), Booking.class);
	}

	String refund(String number, String lastName) {
		return call("refundBooking", number, lastName);
	}

	String refundTerms() {
		var contents = mcp.readResource(new ReadResourceRequest("iberail://terms/refunds")).contents();
		return ((TextResourceContents) contents.get(0)).text();
	}

	private String call(String tool, String number, String lastName) {
		CallToolResult result = mcp
			.callTool(new CallToolRequest(tool, Map.of("bookingNumber", number, "lastName", lastName)));
		String text = ((TextContent) result.content().get(0)).text();
		if (Boolean.TRUE.equals(result.isError())) {
			throw new IllegalStateException(text.lines().findFirst().orElse(text));
		}
		return text;
	}

}
