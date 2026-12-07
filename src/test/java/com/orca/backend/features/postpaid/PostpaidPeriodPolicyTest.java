package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.dto.PeriodAction.CLOSE;
import static com.orca.backend.features.postpaid.dto.PeriodAction.RECORD_PAYMENT;
import static com.orca.backend.features.postpaid.dto.PeriodAction.UPDATE_CLOSING;
import static com.orca.backend.features.postpaid.dto.PeriodAction.UPDATE_PAYMENT;
import static com.orca.backend.features.postpaid.dto.PeriodAction.VIEW_ACTIVITY;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.ADMIN;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.CLOSER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.PAYER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.VIEWER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.orca.backend.features.postpaid.dto.DueState;
import com.orca.backend.features.postpaid.dto.MonthStatus;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidProgressDto;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.service.PostpaidPeriodPolicy;
import com.orca.backend.features.postpaid.service.PostpaidPeriodPolicy.PeriodState;

/** B5, B6, B7, B11, B12, A8, E3, E4 and D22 on the pure lifecycle rules. */
class PostpaidPeriodPolicyTest {

	private static final LocalDate DUE = LocalDate.of(2026, 4, 25);
	private static final long TOTAL = 50_000_000;

	@Test
	void statusFollowsSettledOverduePartialUnpaidOrder() {
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, TOTAL, DUE, DUE.plusDays(30))).isEqualTo(PeriodStatus.SETTLED);
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 0, DUE, DUE.plusDays(1))).isEqualTo(PeriodStatus.OVERDUE);
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 20_000_000, DUE, DUE.plusDays(1))).isEqualTo(PeriodStatus.OVERDUE);
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 20_000_000, DUE, DUE)).isEqualTo(PeriodStatus.PARTIALLY_PAID);
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 0, DUE, DUE.minusDays(10))).isEqualTo(PeriodStatus.UNPAID);
	}

	@Test
	void theDueDateItselfIsNotOverdue() {
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 0, DUE, DUE)).isEqualTo(PeriodStatus.UNPAID);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.UNPAID, DUE, DUE, 7)).isEqualTo(DueState.DUE_SOON);
		assertThat(PostpaidPeriodPolicy.daysUntilDue(DUE, DUE)).isZero();
		assertThat(PostpaidPeriodPolicy.closedStatus(TOTAL, 0, DUE, DUE.plusDays(1))).isEqualTo(PeriodStatus.OVERDUE);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.OVERDUE, DUE, DUE.plusDays(1), 7)).isEqualTo(DueState.OVERDUE);
		assertThat(PostpaidPeriodPolicy.daysUntilDue(DUE, DUE.plusDays(1))).isEqualTo(-1);
	}

	@Test
	void dueSoonCoversZeroToSevenDays() {
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.UNPAID, DUE, DUE.minusDays(7), 7)).isEqualTo(DueState.DUE_SOON);
		assertThat(PostpaidPeriodPolicy.daysUntilDue(DUE, DUE.minusDays(7))).isEqualTo(7);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.UNPAID, DUE, DUE.minusDays(8), 7)).isEqualTo(DueState.NORMAL);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.PARTIALLY_PAID, DUE, DUE.minusDays(3), 7)).isEqualTo(DueState.DUE_SOON);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.UNPAID, DUE, DUE.minusDays(8), 10)).isEqualTo(DueState.DUE_SOON);
	}

	@Test
	void settledAndOpenPeriodsHaveFixedDueStates() {
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.SETTLED, DUE, DUE.plusDays(100), 7)).isEqualTo(DueState.NORMAL);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.SETTLED, DUE, DUE.minusDays(1), 7)).isEqualTo(DueState.NORMAL);
		assertThat(PostpaidPeriodPolicy.dueState(PeriodStatus.OPEN, null, DUE, 7)).isEqualTo(DueState.NONE);
		assertThat(PostpaidPeriodPolicy.daysUntilDue(null, DUE)).isNull();
	}

	@Test
	void progressOnlyForPartialOrOverdueWithPayments() {
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.PARTIALLY_PAID, TOTAL, 25_000_000))
			.isEqualTo(new PostpaidProgressDto(25_000_000, 25_000_000, 50, 50, false));
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.OVERDUE, TOTAL, 20_000_000))
			.isEqualTo(new PostpaidProgressDto(20_000_000, 30_000_000, 40, 60, true));
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.OVERDUE, TOTAL, 0)).isNull();
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.UNPAID, TOTAL, 0)).isNull();
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.SETTLED, TOTAL, TOTAL)).isNull();
		assertThat(PostpaidPeriodPolicy.progress(PeriodStatus.OPEN, TOTAL, 0)).isNull();
	}

	@Test
	void percentRoundsHalfUp() {
		assertThat(PostpaidPeriodPolicy.percent(1, 8)).isEqualTo(13);
		assertThat(PostpaidPeriodPolicy.percent(1, 3)).isEqualTo(33);
		assertThat(PostpaidPeriodPolicy.percent(2, 3)).isEqualTo(67);
		assertThat(PostpaidPeriodPolicy.percent(105_000_000, 100_000_000)).isEqualTo(105);
		assertThat(PostpaidPeriodPolicy.percent(1, 0)).isZero();
		var progress = PostpaidPeriodPolicy.progress(PeriodStatus.PARTIALLY_PAID, 3, 2);
		assertThat(progress.paidPercent() + progress.remainingPercent()).isEqualTo(100);
	}

	@Test
	void monthStatusPriorityIgnoresOpenPeriodsWithoutOrders() {
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of())).isEqualTo(MonthStatus.NO_TRANSACTION);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(PeriodState.open(0)))).isEqualTo(MonthStatus.NO_TRANSACTION);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(closed(PeriodStatus.SETTLED, 1, false), PeriodState.open(0))))
			.isEqualTo(MonthStatus.COMPLETED);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(closed(PeriodStatus.SETTLED, 1, false), PeriodState.open(2))))
			.isEqualTo(MonthStatus.IN_PROGRESS);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(closed(PeriodStatus.UNPAID, 0, true))))
			.isEqualTo(MonthStatus.IN_PROGRESS);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(closed(PeriodStatus.PARTIALLY_PAID, 1, true))))
			.isEqualTo(MonthStatus.IN_PROGRESS);
		assertThat(PostpaidPeriodPolicy.monthStatus(List.of(closed(PeriodStatus.SETTLED, 1, false), closed(PeriodStatus.UNPAID, 0, false),
			closed(PeriodStatus.OVERDUE, 0, true), PeriodState.open(3)))).isEqualTo(MonthStatus.OVERDUE);
	}

	@Test
	void openPeriodOffersCloseOnlyWithOrdersAndClosePermission() {
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, PeriodState.open(3))).containsExactly(CLOSE);
		assertThat(PostpaidPeriodPolicy.availableActions(CLOSER, PeriodState.open(3))).containsExactly(CLOSE);
		assertThat(PostpaidPeriodPolicy.availableActions(PAYER, PeriodState.open(3))).isEmpty();
		assertThat(PostpaidPeriodPolicy.availableActions(VIEWER, PeriodState.open(3))).isEmpty();
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, PeriodState.open(0))).isEmpty();
	}

	@Test
	void latestUnpaidPeriodActionsByActor() {
		var latestUnpaid = closed(PeriodStatus.UNPAID, 0, true);
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, latestUnpaid)).containsExactly(UPDATE_CLOSING, RECORD_PAYMENT,
			VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(CLOSER, latestUnpaid)).containsExactly(UPDATE_CLOSING, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(PAYER, latestUnpaid)).containsExactly(RECORD_PAYMENT, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(VIEWER, latestUnpaid)).containsExactly(VIEW_ACTIVITY);
	}

	@Test
	void latestOverduePeriodWithoutPaymentsKeepsUpdateClosing() {
		var latestOverdue = closed(PeriodStatus.OVERDUE, 0, true);
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, latestOverdue)).containsExactly(UPDATE_CLOSING, RECORD_PAYMENT,
			VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(CLOSER, latestOverdue)).containsExactly(UPDATE_CLOSING, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.editable(latestOverdue)).isTrue();
		var olderOverdue = closed(PeriodStatus.OVERDUE, 0, false);
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, olderOverdue)).containsExactly(RECORD_PAYMENT, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.editable(olderOverdue)).isFalse();
	}

	@Test
	void paymentsRemoveUpdateClosingAndAddUpdatePayment() {
		var partial = closed(PeriodStatus.PARTIALLY_PAID, 2, true);
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, partial)).containsExactly(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.editable(partial)).isFalse();
		var overduePaid = closed(PeriodStatus.OVERDUE, 1, false);
		assertThat(PostpaidPeriodPolicy.availableActions(PAYER, overduePaid)).containsExactly(RECORD_PAYMENT, UPDATE_PAYMENT,
			VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(CLOSER, overduePaid)).containsExactly(VIEW_ACTIVITY);
		var settled = closed(PeriodStatus.SETTLED, 2, true);
		assertThat(PostpaidPeriodPolicy.availableActions(ADMIN, settled)).containsExactly(UPDATE_PAYMENT, VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.availableActions(VIEWER, settled)).containsExactly(VIEW_ACTIVITY);
		assertThat(PostpaidPeriodPolicy.payable(PeriodStatus.SETTLED)).isFalse();
		assertThat(PostpaidPeriodPolicy.payable(PeriodStatus.OPEN)).isFalse();
	}

	@Test
	void updatePaymentOnlyOnTheLatestPaymentForPayers() {
		assertThat(PostpaidPeriodPolicy.paymentActions(PAYER, true)).containsExactly(UPDATE_PAYMENT);
		assertThat(PostpaidPeriodPolicy.paymentActions(ADMIN, true)).containsExactly(UPDATE_PAYMENT);
		assertThat(PostpaidPeriodPolicy.paymentActions(PAYER, false)).isEmpty();
		assertThat(PostpaidPeriodPolicy.paymentActions(CLOSER, true)).isEmpty();
		assertThat(PostpaidPeriodPolicy.paymentActions(VIEWER, true)).isEmpty();
	}

	@Test
	void permissionsGuardCloseAndPay() {
		assertThat(ADMIN.requireView().requireClose().requirePay().requireAll()).isSameAs(ADMIN);
		assertThat(CLOSER.requireClose()).isSameAs(CLOSER);
		assertThat(PAYER.requirePay()).isSameAs(PAYER);
		assertForbidden(() -> PAYER.requireClose());
		assertForbidden(() -> VIEWER.requireClose());
		assertForbidden(() -> CLOSER.requirePay());
		assertForbidden(() -> VIEWER.requirePay());
		assertForbidden(() -> CLOSER.requireAll());
		assertForbidden(() -> PAYER.requireAll());
		assertForbidden(() -> VIEWER.requireAll());
		List.of(ADMIN, CLOSER, PAYER, VIEWER).forEach(actor -> assertThat(actor.requireView()).isSameAs(actor));
	}

	@Test
	void versionMustMatchTheLastRead() {
		PostpaidPeriodPolicy.requireVersion(3, 3);
		assertThatThrownBy(() -> PostpaidPeriodPolicy.requireVersion(2, 3)).isInstanceOfSatisfying(PostpaidException.class,
			error -> assertThat(error.code()).isEqualTo("Postpaid.VersionConflict"));
	}

	private static PeriodState closed(PeriodStatus status, int paymentCount, boolean latest) {
		return new PeriodState(status, 2, paymentCount, latest);
	}

	private static void assertForbidden(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(PostpaidException.class, error -> {
			assertThat(error.code()).isEqualTo("AuthZ.PermissionMissing");
			assertThat(error.status().value()).isEqualTo(403);
		});
	}
}
