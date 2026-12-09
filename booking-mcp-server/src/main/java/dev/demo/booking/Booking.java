package dev.demo.booking;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import com.fasterxml.jackson.annotation.JsonProperty;

public record Booking(String number, String lastName, String from, String to, LocalDate date, int priceEur,
		String status, int refundedEur) {

	/** Computed on every lookup, so no caller has to know today's date. */
	@JsonProperty("daysUntilDeparture")
	public long daysUntilDeparture() {
		return ChronoUnit.DAYS.between(LocalDate.now(), date);
	}

	Booking refunded(int amountEur) {
		return new Booking(number, lastName, from, to, date, priceEur, "REFUNDED", amountEur);
	}

}
