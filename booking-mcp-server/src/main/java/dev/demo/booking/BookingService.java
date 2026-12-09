package dev.demo.booking;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

/**
 * The system of record. Whoever calls it, an agent or a person, the rules are the same.
 */
@Service
public class BookingService {

	static final int CANCELLATION_FEE_EUR = 40;

	private final Map<String, Booking> bookings = new ConcurrentHashMap<>();

	BookingService() {
		LocalDate today = LocalDate.now();
		add(new Booking("101", "Santos", "Lisbon", "Porto", today.plusDays(1), 45, "CONFIRMED", 0));
		add(new Booking("102", "Costa", "Porto", "Madrid", today.plusDays(9), 89, "CONFIRMED", 0));
		add(new Booking("103", "Silva", "Porto", "Paris", today.plusDays(12), 420, "CONFIRMED", 0));
		// Benchmark bookings: enough cases for 12 tickets, each refunded at most once per run
		add(new Booking("104", "Pereira", "Lisbon", "Seville", today.plusDays(20), 130, "CONFIRMED", 0));
		add(new Booking("105", "Almeida", "Porto", "Vigo", today.plusDays(5), 60, "CONFIRMED", 0));
		add(new Booking("106", "Ferreira", "Faro", "Lisbon", today, 75, "CONFIRMED", 0));
		add(new Booking("107", "Gomes", "Lisbon", "Barcelona", today.plusDays(30), 300, "CONFIRMED", 0));
		add(new Booking("108", "Rocha", "Braga", "Madrid", today.plusDays(3), 140, "CONFIRMED", 0));
		add(new Booking("109", "Martins", "Coimbra", "Porto", today.plusDays(15), 55, "REFUNDED", 15));
		add(new Booking("110", "Lima", "Lisbon", "Madrid", today.plusDays(7), 95, "CONFIRMED", 0));
		add(new Booking("111", "Nunes", "Porto", "Lisbon", today.plusDays(10), 80, "CONFIRMED", 0));
	}

	private void add(Booking booking) {
		bookings.put(booking.number(), booking);
	}

	public Booking find(String number, String lastName) {
		Booking booking = bookings.get(number);
		if (booking == null || !booking.lastName().equalsIgnoreCase(lastName)) {
			throw new IllegalArgumentException("No booking " + number + " for that last name");
		}
		return booking;
	}

	public Refund refund(String number, String lastName, String approvedBy) {
		Booking booking = find(number, lastName);
		if (!booking.status().equals("CONFIRMED")) {
			throw new IllegalStateException("Booking " + number + " is already " + booking.status());
		}
		long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), booking.date());
		if (daysLeft < 2) {
			throw new IllegalStateException("Booking " + number + " departs in " + daysLeft
					+ " day(s): inside the 48-hour window, no refund");
		}
		int refunded = booking.priceEur() - CANCELLATION_FEE_EUR;
		bookings.put(number, booking.refunded(refunded));
		return new Refund(number, refunded, CANCELLATION_FEE_EUR, "REFUNDED", approvedBy);
	}

	public record Refund(String bookingNumber, int refundedEur, int feeEur, String status, String approvedBy) {
	}

}
