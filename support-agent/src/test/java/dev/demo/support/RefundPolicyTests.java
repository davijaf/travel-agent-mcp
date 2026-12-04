package dev.demo.support;

import java.time.LocalDate;

import dev.demo.support.RefundPolicy.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RefundPolicyTests {

	private final LocalDate today = LocalDate.of(2026, 12, 4);

	@Test
	void refusesInsideThe48HourWindow() {
		var check = RefundPolicy.check(booking(today.plusDays(1), 45, "CONFIRMED"), today);
		assertThat(check.verdict()).isEqualTo(Verdict.REFUSED);
	}

	@Test
	void refundsSmallAmountsAutomatically() {
		var check = RefundPolicy.check(booking(today.plusDays(9), 89, "CONFIRMED"), today);
		assertThat(check.verdict()).isEqualTo(Verdict.AUTOMATIC);
		assertThat(check.refundEur()).isEqualTo(49);
	}

	@Test
	void asksASupervisorAbove100Eur() {
		var check = RefundPolicy.check(booking(today.plusDays(12), 420, "CONFIRMED"), today);
		assertThat(check.verdict()).isEqualTo(Verdict.NEEDS_APPROVAL);
		assertThat(check.refundEur()).isEqualTo(380);
	}

	@Test
	void refusesABookingAlreadyRefunded() {
		var check = RefundPolicy.check(booking(today.plusDays(12), 420, "REFUNDED"), today);
		assertThat(check.verdict()).isEqualTo(Verdict.REFUSED);
	}

	private Booking booking(LocalDate date, int price, String status) {
		return new Booking("1", "Test", "Porto", "Paris", date, price, status, 0);
	}

}
