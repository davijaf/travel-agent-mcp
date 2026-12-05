package dev.demo.support;

import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.modern.McpSchema.CallToolResult;
import io.modelcontextprotocol.modern.McpSchema.ElicitResult;
import io.modelcontextprotocol.modern.McpSchema.TextContent;
import io.modelcontextprotocol.modern.McpSchema.TextResourceContents;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.mcp.modern.client.SyncModernMcpConnection;
import org.springframework.stereotype.Component;

/**
 * The Java side of the MCP connection: the graph calls the booking server through it,
 * without asking the model.
 */
@Component
class BookingClient {

	private final SyncModernMcpConnection bookings;

	private final JsonMapper json;

	BookingClient(List<SyncModernMcpConnection> connections, JsonMapper json) {
		this.bookings = connections.get(0);
		this.json = json;
	}

	Booking getBooking(String number, String lastName) {
		return json.readValue(text(mcp().tool("getBooking").arguments(args(number, lastName)).call()), Booking.class);
	}

	/**
	 * If the server asks who approved the refund (a multi round-trip request), the answer
	 * comes from the graph's approve node, never from the model. No approver, no refund.
	 */
	String refund(String number, String lastName, String approvedBy) {
		return text(mcp().tool("refundBooking")
			.arguments(args(number, lastName))
			.formElicitation(request -> approvedBy == null ? ElicitResult.decline()
					: ElicitResult.accept(Map.of("approvedBy", approvedBy)))
			.call());
	}

	String refundTerms() {
		return ((TextResourceContents) mcp().resource("iberail://terms/refunds").read().contents().get(0)).text();
	}

	private McpSyncClient mcp() {
		return bookings.client();
	}

	private static Map<String, Object> args(String number, String lastName) {
		return Map.of("bookingNumber", number, "lastName", lastName);
	}

	private static String text(CallToolResult result) {
		String text = ((TextContent) result.content().get(0)).text();
		if (Boolean.TRUE.equals(result.isError())) {
			throw new IllegalStateException(text.lines().findFirst().orElse(text));
		}
		return text;
	}

}
