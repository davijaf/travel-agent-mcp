package dev.demo.booking;

import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * What this server offers to any MCP client: two tools and one resource.
 */
@Component
public class BookingMcpTools {

	private final BookingService bookings;

	private final Resource terms;

	BookingMcpTools(BookingService bookings, @Value("classpath:refund-terms.txt") Resource terms) {
		this.bookings = bookings;
		this.terms = terms;
	}

	@McpTool(name = "getBooking", description = "Get the details of a train booking")
	public Booking getBooking(@McpToolParam(description = "Booking number, like 103") String bookingNumber,
			@McpToolParam(description = "Last name of the passenger") String lastName) {
		return bookings.find(bookingNumber, lastName);
	}

	@McpTool(name = "refundBooking", description = "Cancel a booking and refund it, minus the cancellation fee")
	public BookingService.Refund refundBooking(
			@McpToolParam(description = "Booking number, like 103") String bookingNumber,
			@McpToolParam(description = "Last name of the passenger") String lastName) {
		return bookings.refund(bookingNumber, lastName);
	}

	@McpResource(uri = "iberail://terms/refunds", name = "refund-terms", description = "Iberail refund terms",
			mimeType = "text/plain")
	public String refundTerms() throws IOException {
		return terms.getContentAsString(StandardCharsets.UTF_8);
	}

}
