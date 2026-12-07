package com.orca.backend.features.postpaid.service;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

import com.orca.backend.features.postpaid.dto.PaymentTermBasis;

/** Payment due date of a closing from the supplier's contract terms (D7, UC12.05.03 row 5). */
public final class PostpaidDueDateCalculator {

	private PostpaidDueDateCalculator() {
	}

	/**
	 * {@code monthEnd}: last day of the end date's month plus the term; {@code closingDate}: end date plus the term;
	 * {@code invoiceDate}: invoice date plus the term, falling back to the end date while there is no invoice.
	 */
	public static LocalDate dueDate(PaymentTermBasis basis, int termDays, LocalDate endDate, LocalDate invoiceDate) {
		Objects.requireNonNull(basis, "basis");
		Objects.requireNonNull(endDate, "endDate");
		if (termDays < 0) {
			throw new IllegalArgumentException("termDays must not be negative");
		}
		LocalDate base = switch (basis) {
			case MONTH_END -> endDate.with(TemporalAdjusters.lastDayOfMonth());
			case CLOSING_DATE -> endDate;
			case INVOICE_DATE -> invoiceDate == null ? endDate : invoiceDate;
		};
		return base.plusDays(termDays);
	}
}
