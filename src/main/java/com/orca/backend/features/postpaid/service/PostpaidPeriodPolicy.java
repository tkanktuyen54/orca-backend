package com.orca.backend.features.postpaid.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.orca.backend.features.postpaid.dto.DueState;
import com.orca.backend.features.postpaid.dto.MonthStatus;
import com.orca.backend.features.postpaid.dto.PeriodAction;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidProgressDto;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;

/** Read-time lifecycle rules of a period and a month (D3, D4, D5, D8, D13, D22). Pure functions without I/O. */
public final class PostpaidPeriodPolicy {

	private PostpaidPeriodPolicy() {
	}

	/** D4: settled, then overdue when {@code today > dueDate} (even without payments), then partially paid, then unpaid. */
	public static PeriodStatus closedStatus(long totalAmount, long paidAmount, LocalDate dueDate, LocalDate today) {
		if (paidAmount >= totalAmount) {
			return PeriodStatus.SETTLED;
		}
		if (today.isAfter(dueDate)) {
			return PeriodStatus.OVERDUE;
		}
		return paidAmount > 0 ? PeriodStatus.PARTIALLY_PAID : PeriodStatus.UNPAID;
	}

	public static Integer daysUntilDue(LocalDate dueDate, LocalDate today) {
		return dueDate == null ? null : Math.toIntExact(ChronoUnit.DAYS.between(today, dueDate));
	}

	/** D13: {@code none} for the open period, {@code normal} once settled, else overdue, due soon within the threshold, or normal. */
	public static DueState dueState(PeriodStatus status, LocalDate dueDate, LocalDate today, int dueSoonDays) {
		if (status == PeriodStatus.OPEN || dueDate == null) {
			return DueState.NONE;
		}
		if (status == PeriodStatus.SETTLED) {
			return DueState.NORMAL;
		}
		int days = daysUntilDue(dueDate, today);
		if (days < 0) {
			return DueState.OVERDUE;
		}
		return days <= dueSoonDays ? DueState.DUE_SOON : DueState.NORMAL;
	}

	/** Progress block for partially paid periods and overdue periods that already have a payment. */
	public static PostpaidProgressDto progress(PeriodStatus status, long totalAmount, long paidAmount) {
		boolean overdue = status == PeriodStatus.OVERDUE;
		if (!(status == PeriodStatus.PARTIALLY_PAID || overdue && paidAmount > 0)) {
			return null;
		}
		int paidPercent = percent(paidAmount, totalAmount);
		return new PostpaidProgressDto(paidAmount, totalAmount - paidAmount, paidPercent, 100 - paidPercent, overdue);
	}

	/** D3: months only count periods with purchase orders, so an open period without orders never makes a month in progress. */
	public static MonthStatus monthStatus(Collection<PeriodState> periods) {
		var counted = periods.stream().filter(period -> period.purchaseOrderCount() > 0).map(PeriodState::status).toList();
		if (counted.isEmpty()) {
			return MonthStatus.NO_TRANSACTION;
		}
		if (counted.contains(PeriodStatus.OVERDUE)) {
			return MonthStatus.OVERDUE;
		}
		return counted.stream().allMatch(PeriodStatus.SETTLED::equals) ? MonthStatus.COMPLETED : MonthStatus.IN_PROGRESS;
	}

	/** Actions in contract order; the open period only offers {@code close}, and only when it has purchase orders (D22). */
	public static List<PeriodAction> availableActions(PostpaidActor actor, PeriodState period) {
		List<PeriodAction> actions = new ArrayList<>();
		if (period.status() == PeriodStatus.OPEN) {
			if (period.purchaseOrderCount() > 0 && actor.canClose()) {
				actions.add(PeriodAction.CLOSE);
			}
			return List.copyOf(actions);
		}
		if (actor.canClose() && editable(period)) {
			actions.add(PeriodAction.UPDATE_CLOSING);
		}
		if (actor.canPay() && payable(period.status())) {
			actions.add(PeriodAction.RECORD_PAYMENT);
		}
		if (actor.canPay() && period.paymentCount() > 0) {
			actions.add(PeriodAction.UPDATE_PAYMENT);
		}
		if (actor.canView()) {
			actions.add(PeriodAction.VIEW_ACTIVITY);
		}
		return List.copyOf(actions);
	}

	/** {@code updatePayment} only on the payment with the highest {@code no}. */
	public static List<PeriodAction> paymentActions(PostpaidActor actor, boolean latestPayment) {
		return actor.canPay() && latestPayment ? List.of(PeriodAction.UPDATE_PAYMENT) : List.of();
	}

	/** D8: only the supplier's latest closed period without payments can be re-closed, including when it is overdue. */
	public static boolean editable(PeriodState period) {
		return period.status() != PeriodStatus.OPEN && period.latestClosed() && period.paymentCount() == 0;
	}

	public static boolean payable(PeriodStatus status) {
		return status != PeriodStatus.OPEN && status != PeriodStatus.SETTLED;
	}

	/** K8: the client sends the version of its last read; any other value is a conflict. */
	public static void requireVersion(int sentVersion, int currentVersion) {
		if (sentVersion != currentVersion) {
			throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
		}
	}

	/** {@code part / whole × 100} rounded HALF_UP to an integer; 0 when {@code whole} is 0. */
	public static int percent(long part, long whole) {
		if (whole == 0) {
			return 0;
		}
		return BigDecimal.valueOf(part).multiply(BigDecimal.valueOf(100))
			.divide(BigDecimal.valueOf(whole), 0, RoundingMode.HALF_UP).intValueExact();
	}

	/** Facts the policy needs about one period, closed or open. */
	public record PeriodState(PeriodStatus status, int purchaseOrderCount, int paymentCount, boolean latestClosed) {

		public static PeriodState open(int purchaseOrderCount) {
			return new PeriodState(PeriodStatus.OPEN, purchaseOrderCount, 0, false);
		}
	}
}
