package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.orca.backend.features.postpaid.dto.DueState;
import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository.PurchaseOrderRecord;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;
import com.orca.backend.features.postpaid.service.PostpaidPeriodPolicy.PeriodState;

/**
 * Periods of one supplier as read at {@code today}: closed periods by start date and the virtual open period, if it has a valid
 * start date (D8, D22). Built by {@link PostpaidLedgerService#load}; immutable.
 */
public record PostpaidLedger(SupplierRecord supplier, LocalDate today, List<Period> closedPeriods, Period openPeriod,
	List<PurchaseOrderRecord> openPurchaseOrders) {

	public PostpaidLedger {
		closedPeriods = List.copyOf(closedPeriods);
		openPurchaseOrders = List.copyOf(openPurchaseOrders);
	}

	/** Version a client sends when closing the open period (K8). */
	public int ledgerVersion() {
		return supplier.ledgerVersion();
	}

	public Optional<Period> open() {
		return Optional.ofNullable(openPeriod);
	}

	public Optional<Period> latestClosed() {
		return closedPeriods.isEmpty() ? Optional.empty() : Optional.of(closedPeriods.getLast());
	}

	public Optional<Period> find(long periodId) {
		return closedPeriods.stream().filter(period -> period.id() == periodId).findFirst();
	}

	/** Closed periods then the open period. */
	public List<Period> periods() {
		List<Period> all = new ArrayList<>(closedPeriods);
		open().ifPresent(all::add);
		return all;
	}

	/** Periods of the month by start date, the open period last (D10). It only belongs to the current month. */
	public List<Period> periodsIn(YearMonth month) {
		List<Period> periods = new ArrayList<>(closedPeriods.stream().filter(period -> period.month().equals(month))
			.sorted(Comparator.comparing(Period::startDate).thenComparing(Period::id)).toList());
		open().filter(period -> period.month().equals(month)).ifPresent(periods::add);
		return periods;
	}

	/** One closed or open period. {@code id}, {@code closedAt}, {@code closedBy} and {@code dueDate} are null for the open one. */
	public record Period(Long id, YearMonth month, PeriodStatus status, LocalDate startDate, LocalDate endDate, long totalAmount,
		long paidAmount, int purchaseOrderCount, int documentCount, int paymentCount, LocalDate dueDate, DueState dueState,
		Integer daysUntilDue, PaymentTermBasis paymentTermBasis, int paymentTermDays, LocalDate invoiceDate, Instant closedAt,
		Long closedBy, Instant updatedAt, Long updatedBy, int version, boolean latestClosed) {

		public boolean isTentative() {
			return status == PeriodStatus.OPEN;
		}

		public long remainingAmount() {
			return totalAmount - paidAmount;
		}

		public PeriodState state() {
			return new PeriodState(status, purchaseOrderCount, paymentCount, latestClosed);
		}
	}
}
