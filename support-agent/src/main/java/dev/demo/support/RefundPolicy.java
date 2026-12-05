package dev.demo.support;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * The guardrail. Plain Java, no model: a prompt can be talked out of a rule, an if cannot.
 */
final class RefundPolicy {

	static final int FEE_EUR = 40;

	static final int APPROVAL_ABOVE_EUR = 100;

	enum Verdict {

		REFUSED, AUTOMATIC, NEEDS_APPROVAL

	}

	record Check(Verdict verdict, String reason, Booking booking, int refundEur, String approvedBy) {

		Check(Verdict verdict, String reason, Booking booking, int refundEur) {
			this(verdict, reason, booking, refundEur, null);
		}

		Check approvedBy(String supervisor) {
			return new Check(verdict, reason, booking, refundEur, supervisor);
		}

	}

	static Check check(Booking booking, LocalDate today) {
		long daysLeft = ChronoUnit.DAYS.between(today, booking.date());
		int refund = booking.priceEur() - FEE_EUR;
		if (!booking.status().equals("CONFIRMED")) {
			return new Check(Verdict.REFUSED, "the booking is already " + booking.status(), booking, 0);
		}
		if (daysLeft < 2) {
			return new Check(Verdict.REFUSED, "it departs in " + daysLeft + " day(s), inside the 48-hour window",
					booking, 0);
		}
		if (refund > APPROVAL_ABOVE_EUR) {
			return new Check(Verdict.NEEDS_APPROVAL, "refunds above " + APPROVAL_ABOVE_EUR + " EUR need a supervisor",
					booking, refund);
		}
		return new Check(Verdict.AUTOMATIC, "within the rules", booking, refund);
	}

	private RefundPolicy() {
	}

}
