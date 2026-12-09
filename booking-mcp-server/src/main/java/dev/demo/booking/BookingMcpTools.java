package dev.demo.booking;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.modern.McpSchema.CacheScope;
import io.modelcontextprotocol.modern.McpSchema.CallToolOutcome;
import io.modelcontextprotocol.modern.McpSchema.CallToolResult;
import io.modelcontextprotocol.modern.McpSchema.ElicitFormRequest;
import io.modelcontextprotocol.modern.McpSchema.ElicitResult;
import io.modelcontextprotocol.modern.McpSchema.InputRequiredResult;
import io.modelcontextprotocol.modern.McpSchema.TextContent;
import tools.jackson.databind.json.JsonMapper;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpModernRequestContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * What this server offers to any MCP client: two tools and one resource, over the
 * stateless MCP 2026-07-28 protocol.
 */
@Component
public class BookingMcpTools {

	private static final Log log = LogFactory.getLog("booking.mcp");

	/** Above this refund, the server itself asks who approved it. */
	static final int SUPERVISOR_ABOVE_EUR = 100;

	private final BookingService bookings;

	private final Resource terms;

	private final JsonMapper json;

	BookingMcpTools(BookingService bookings, @Value("classpath:refund-terms.txt") Resource terms, JsonMapper json) {
		this.bookings = bookings;
		this.terms = terms;
		this.json = json;
	}

	@McpTool(name = "getBooking", description = """
			Look up one train booking. Needs both the booking number and the passenger's last name, \
			and they must belong to the same booking (the name match ignores case). Returns the \
			route (from, to), travel date, price in EUR, status (CONFIRMED or REFUNDED) and the \
			amount already refunded. Fails with "No booking <number> for that last name" when the \
			number is unknown or the name does not match; it does not say which. Read-only: it \
			never changes a booking.""",
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public Booking getBooking(@McpToolParam(description = "Booking number, like 103") String bookingNumber,
			@McpToolParam(description = "Last name of the passenger") String lastName) {
		return bookings.find(bookingNumber, lastName);
	}

	/**
	 * A refund above 100 EUR takes two round trips (MCP Multi Round-Trip Requests). The
	 * first call answers "input required: who approved this?"; the client retries the same
	 * call with the answer. Nothing is held on the server between the two calls.
	 */
	@McpTool(name = "refundBooking", description = """
			Cancel a confirmed booking and refund its price minus the 40 EUR cancellation fee. \
			This cannot be undone. Fails if the booking is already refunded or departs in less \
			than 2 days. When the refund is above 100 EUR the first call returns "input required" \
			asking which supervisor approved it; repeat the same call with that name, and without \
			one the refund is refused. Returns the booking number, refunded amount, fee, status \
			and approver.""",
			annotations = @McpTool.McpAnnotations(destructiveHint = true, openWorldHint = false))
	public CallToolOutcome refundBooking(
			@McpToolParam(description = "Booking number, like 103") String bookingNumber,
			@McpToolParam(description = "Last name of the passenger") String lastName, McpModernRequestContext ctx) {
		Booking booking = bookings.find(bookingNumber, lastName);
		int refund = booking.priceEur() - BookingService.CANCELLATION_FEE_EUR;
		String approvedBy = null;
		if (refund > SUPERVISOR_ABOVE_EUR) {
			ElicitResult answer = ctx.inputResponse("supervisor", ElicitResult.class);
			if (answer == null) {
				log.info("refund %s: %d EUR, input required (who approved?)".formatted(bookingNumber, refund));
				return InputRequiredResult.builder()
					.elicit("supervisor", new ElicitFormRequest(
							"Refund of %d EUR for booking %s: who approved it?".formatted(refund, bookingNumber),
							Map.of("type", "object", "properties",
									Map.of("approvedBy", Map.of("type", "string", "description", "Supervisor name")),
									"required", List.of("approvedBy")),
							null))
					.build();
			}
			Object name = answer.content() != null ? answer.content().get("approvedBy") : null;
			if (answer.action() != ElicitResult.Action.ACCEPT || name == null || name.toString().isBlank()) {
				throw new IllegalStateException("Refund of booking " + bookingNumber + " was not approved");
			}
			approvedBy = name.toString();
		}
		BookingService.Refund done = bookings.refund(bookingNumber, lastName, approvedBy);
		log.info("refund %s: %d EUR refunded%s".formatted(bookingNumber, refund,
				approvedBy != null ? ", approved by " + approvedBy : ""));
		return CallToolResult.builder()
			.addContent(new TextContent(null, json.writeValueAsString(done), null))
			.structuredContent(done)
			.build();
	}

	// Static terms: clients may cache them for an hour and share the cached copy
	@McpResource(uri = "iberail://terms/refunds", name = "refund-terms", description = "Iberail refund terms",
			mimeType = "text/plain", ttlMs = 3_600_000, cacheScope = CacheScope.PUBLIC)
	public String refundTerms() throws IOException {
		return terms.getContentAsString(StandardCharsets.UTF_8);
	}

}
