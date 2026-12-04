package dev.demo.support;

import java.time.LocalDate;

public record Booking(String number, String lastName, String from, String to, LocalDate date, int priceEur,
		String status, int refundedEur) {
}
