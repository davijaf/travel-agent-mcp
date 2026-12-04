package dev.demo.booking;

import java.time.LocalDate;

public record Booking(String number, String lastName, String from, String to, LocalDate date, int priceEur,
		String status) {

	Booking refunded() {
		return new Booking(number, lastName, from, to, date, priceEur, "REFUNDED");
	}

}
