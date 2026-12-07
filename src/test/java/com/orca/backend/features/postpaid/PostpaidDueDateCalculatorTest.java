package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.service.PostpaidDueDateCalculator.dueDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.orca.backend.features.postpaid.dto.PaymentTermBasis;

/** C3: due date for the three {@code paymentTermBasis} values (D7, GĐ 9). */
class PostpaidDueDateCalculatorTest {

	private static final LocalDate END = LocalDate.of(2026, 4, 10);

	@Test
	void closingDateAddsTheTermToTheEndDate() {
		assertThat(dueDate(PaymentTermBasis.CLOSING_DATE, 15, END, null)).isEqualTo(LocalDate.of(2026, 4, 25));
		assertThat(dueDate(PaymentTermBasis.CLOSING_DATE, 0, END, null)).isEqualTo(END);
		assertThat(dueDate(PaymentTermBasis.CLOSING_DATE, 30, LocalDate.of(2026, 12, 20), null)).isEqualTo(LocalDate.of(2027, 1, 19));
	}

	@Test
	void monthEndAddsTheTermToTheLastDayOfTheEndDateMonth() {
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 10, END, null)).isEqualTo(LocalDate.of(2026, 5, 10));
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 10, LocalDate.of(2026, 4, 30), null)).isEqualTo(LocalDate.of(2026, 5, 10));
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 0, LocalDate.of(2028, 2, 3), null)).isEqualTo(LocalDate.of(2028, 2, 29));
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 0, LocalDate.of(2027, 2, 3), null)).isEqualTo(LocalDate.of(2027, 2, 28));
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 5, LocalDate.of(2026, 12, 1), null)).isEqualTo(LocalDate.of(2027, 1, 5));
	}

	@Test
	void invoiceDateUsesTheInvoiceAndFallsBackToTheEndDateWithoutOne() {
		assertThat(dueDate(PaymentTermBasis.INVOICE_DATE, 7, END, LocalDate.of(2026, 4, 12))).isEqualTo(LocalDate.of(2026, 4, 19));
		assertThat(dueDate(PaymentTermBasis.INVOICE_DATE, 7, END, null)).isEqualTo(LocalDate.of(2026, 4, 17));
	}

	@Test
	void invoiceDateIsIgnoredByTheOtherBases() {
		var invoice = LocalDate.of(2026, 4, 1);
		assertThat(dueDate(PaymentTermBasis.CLOSING_DATE, 15, END, invoice)).isEqualTo(LocalDate.of(2026, 4, 25));
		assertThat(dueDate(PaymentTermBasis.MONTH_END, 10, END, invoice)).isEqualTo(LocalDate.of(2026, 5, 10));
	}

	@Test
	void rejectsMissingInputs() {
		assertThatThrownBy(() -> dueDate(null, 1, END, null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> dueDate(PaymentTermBasis.CLOSING_DATE, 1, null, null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> dueDate(PaymentTermBasis.CLOSING_DATE, -1, END, null)).isInstanceOf(IllegalArgumentException.class);
	}
}
