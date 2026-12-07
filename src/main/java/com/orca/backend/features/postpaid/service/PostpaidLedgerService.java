package com.orca.backend.features.postpaid.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidMonthSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidPaymentDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodDetailDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidPurchaseOrderDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidMutationResponse;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository.DocumentRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.PaymentRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.PaymentTotals;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.PeriodRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository.PurchaseOrderRecord;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;

/** Builds the period list of a supplier (closed periods plus the virtual open period) and the shared read DTOs. */
@Service
public class PostpaidLedgerService {

	private final PostpaidSupplierRepository suppliers;
	private final PostpaidPeriodRepository periods;
	private final PostpaidPurchaseOrderRepository purchaseOrders;
	private final PostpaidPaymentRepository payments;
	private final PostpaidDocumentRepository documents;
	private final PostpaidTime time;
	private final int dueSoonDays;

	public PostpaidLedgerService(PostpaidSupplierRepository suppliers, PostpaidPeriodRepository periods,
		PostpaidPurchaseOrderRepository purchaseOrders, PostpaidPaymentRepository payments, PostpaidDocumentRepository documents,
		PostpaidTime time, PostpaidProperties properties) {
		this.suppliers = suppliers;
		this.periods = periods;
		this.purchaseOrders = purchaseOrders;
		this.payments = payments;
		this.documents = documents;
		this.time = time;
		this.dueSoonDays = properties.dueSoonDays();
	}

	public SupplierRecord requireSupplier(long supplierId, PostpaidFlow flow) {
		return suppliers.findById(supplierId, flow).orElseThrow(() -> PostpaidException.of(PostpaidError.SUPPLIER_NOT_FOUND));
	}

	/** Locks the supplier row inside the caller's transaction; closing and payment mutations take this lock first. */
	@Transactional(propagation = Propagation.MANDATORY)
	public SupplierRecord lockSupplier(long supplierId, PostpaidFlow flow) {
		return suppliers.lockById(supplierId, flow).orElseThrow(() -> PostpaidException.of(PostpaidError.SUPPLIER_NOT_FOUND));
	}

	public PeriodRecord requirePeriod(long periodId) {
		return periods.findById(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND));
	}

	/** Locks the period row inside the caller's transaction, always after {@link #lockSupplier} of its supplier. */
	@Transactional(propagation = Propagation.MANDATORY)
	public PeriodRecord lockPeriod(long periodId) {
		return periods.lockById(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND));
	}

	/**
	 * Locks the period's supplier, then the period: the one lock order of every closing and payment mutation. Locking the period
	 * first would wait in a cycle with a closing, since inserting a notification takes a shared lock on the supplier row through
	 * its foreign key. The supplier id is read without a lock and never changes. Callers run in {@code READ_COMMITTED}, so this
	 * read takes no snapshot and the guards read after both locks see every mutation committed before them.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public LockedPeriod lockSupplierAndPeriod(long periodId) {
		var stored = requirePeriod(periodId);
		var supplier = lockSupplier(stored.supplierId(), stored.flow());
		return new LockedPeriod(supplier, lockPeriod(periodId));
	}

	public PostpaidLedger load(long supplierId, PostpaidFlow flow) {
		return load(requireSupplier(supplierId, flow));
	}

	/** Ledger of the supplier that owns the period; 404 {@code PeriodNotFound} when the period does not exist. */
	public PostpaidLedger loadForPeriod(long periodId) {
		var period = requirePeriod(periodId);
		return load(requireSupplier(period.supplierId(), period.flow()));
	}

	public PostpaidLedger load(SupplierRecord supplier) {
		LocalDate today = time.today();
		var records = periods.findBySupplier(supplier.id());
		var orderCounts = purchaseOrders.countByPeriod(supplier.id());
		var documentCounts = documents.countByPeriod(supplier.id());
		var paymentTotals = payments.totalsByPeriod(supplier.id());
		List<Period> closed = new ArrayList<>();
		for (int index = 0; index < records.size(); index++) {
			var record = records.get(index);
			var totals = paymentTotals.getOrDefault(record.id(), PaymentTotals.NONE);
			closed.add(closedPeriod(record, today, totals, orderCounts.getOrDefault(record.id(), 0),
				documentCounts.getOrDefault(record.id(), 0), index == records.size() - 1));
		}
		Optional<LocalDate> start = closed.isEmpty()
			? purchaseOrders.earliestUnclosedOrderedAt(supplier.id()).map(time::dateOf)
			: Optional.of(closed.getLast().endDate().plusDays(1));
		if (start.isEmpty() || start.get().isAfter(today)) {
			return new PostpaidLedger(supplier, today, closed, null, List.of());
		}
		var openOrders = purchaseOrders.findUnclosed(supplier.id(), time.startOf(start.get()), time.startOf(today.plusDays(1)));
		long total = openOrders.stream().mapToLong(PurchaseOrderRecord::amount).sum();
		var open = new Period(null, YearMonth.from(today), PeriodStatus.OPEN, start.get(), today, total, 0, openOrders.size(), 0, 0,
			null, PostpaidPeriodPolicy.dueState(PeriodStatus.OPEN, null, today, dueSoonDays), null, supplier.paymentTermBasis(),
			supplier.paymentTermDays() == null ? 0 : supplier.paymentTermDays(), null, null, null, null, null,
			supplier.ledgerVersion(), false);
		return new PostpaidLedger(supplier, today, closed, open, openOrders);
	}

	public PostpaidPeriodSummaryDto summary(PostpaidLedger ledger, Period period, PostpaidActor actor) {
		return new PostpaidPeriodSummaryDto(period.id(), ledger.supplier().id(), PostpaidFlow.PURCHASE, period.month(), period.status(),
			period.isTentative(), period.startDate(), period.endDate(), period.closedAt(),
			PostpaidActorResolver.refOrNull(period.closedBy()),
			period.totalAmount(), period.paidAmount(), period.remainingAmount(), period.dueDate(), period.dueState(),
			period.daysUntilDue(), period.purchaseOrderCount(), period.documentCount(), period.paymentCount(), period.version(),
			PostpaidPeriodPolicy.availableActions(actor, period.state()));
	}

	public PostpaidPeriodDetailDto detail(PostpaidLedger ledger, Period period, PostpaidActor actor) {
		List<PostpaidPurchaseOrderDto> orders = (period.isTentative() ? ledger.openPurchaseOrders()
			: purchaseOrders.findByPeriod(period.id()))
			.stream().map(PurchaseOrderRecord::toDto).toList();
		var attached = period.isTentative() ? List.<DocumentRecord>of() : documents.findByPeriod(period.id());
		var paymentRows = period.isTentative() ? List.<PaymentRecord>of() : payments.findByPeriod(period.id());
		int latestNo = paymentRows.stream().mapToInt(PaymentRecord::no).max().orElse(0);
		List<PostpaidPaymentDto> paymentDtos = paymentRows.stream().map(payment -> new PostpaidPaymentDto(payment.id(), payment.no(),
			payment.type(), payment.amount(), payment.paidAt(), PostpaidActorResolver.ref(payment.recordedBy()), payment.recordedAt(),
			PostpaidActorResolver.refOrNull(payment.updatedBy()), payment.updatedAt(),
			PostpaidPeriodPolicy.paymentActions(actor, payment.no() == latestNo))).toList();
		return new PostpaidPeriodDetailDto(summary(ledger, period, actor), period.paymentTermBasis(), period.paymentTermDays(),
			period.invoiceDate(), period.updatedAt(), PostpaidActorResolver.refOrNull(period.updatedBy()),
			PostpaidPeriodPolicy.progress(period.status(), period.totalAmount(), period.paidAmount()), orders,
			attached.stream().map(DocumentRecord::toDto).toList(), paymentDtos);
	}

	/** Detail of the closed period; 404 {@code PeriodNotFound} when the ledger has no such period. */
	public PostpaidPeriodDetailDto detail(PostpaidLedger ledger, long periodId, PostpaidActor actor) {
		return detail(ledger, ledger.find(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND)), actor);
	}

	public PostpaidMonthSummaryDto month(PostpaidLedger ledger, YearMonth month) {
		var inMonth = ledger.periodsIn(month);
		return new PostpaidMonthSummaryDto(month, month.getYear(), month.getMonthValue(),
			PostpaidPeriodPolicy.monthStatus(inMonth.stream().map(Period::state).toList()),
			inMonth.stream().mapToLong(Period::totalAmount).sum(), inMonth.size(), month.equals(YearMonth.from(ledger.today())));
	}

	/** Months of the year, newest first: December to January, or the current month to January (D10). */
	public List<PostpaidMonthSummaryDto> months(PostpaidLedger ledger, int year) {
		var current = YearMonth.from(ledger.today());
		if (year > current.getYear()) {
			throw PostpaidException.of(PostpaidError.YEAR_INVALID);
		}
		var month = year == current.getYear() ? current : YearMonth.of(year, 12);
		List<PostpaidMonthSummaryDto> months = new ArrayList<>();
		for (; month.getYear() == year; month = month.minusMonths(1)) {
			months.add(month(ledger, month));
		}
		return months;
	}

	/**
	 * Response of a closing or payment mutation, read after the change in the same transaction. {@code affectedMonths} are
	 * returned newest first without duplicates.
	 */
	public PostpaidMutationResponse mutation(long periodId, PostpaidActor actor, Collection<YearMonth> affectedMonths, String message) {
		var ledger = loadForPeriod(periodId);
		var open = ledger.open().map(period -> summary(ledger, period, actor)).orElse(null);
		var months = affectedMonths.stream().distinct().sorted(Comparator.reverseOrder()).map(month -> month(ledger, month)).toList();
		return new PostpaidMutationResponse(detail(ledger, periodId, actor), open, months, message);
	}

	public record LockedPeriod(SupplierRecord supplier, PeriodRecord period) {
	}

	private Period closedPeriod(PeriodRecord record, LocalDate today, PaymentTotals totals, int orderCount, int documentCount,
		boolean latest) {
		var status = PostpaidPeriodPolicy.closedStatus(record.totalAmount(), totals.paidAmount(), record.dueDate(), today);
		return new Period(record.id(), record.month(), status, record.startDate(), record.endDate(), record.totalAmount(),
			totals.paidAmount(), orderCount, documentCount, totals.paymentCount(), record.dueDate(),
			PostpaidPeriodPolicy.dueState(status, record.dueDate(), today, dueSoonDays),
			PostpaidPeriodPolicy.daysUntilDue(record.dueDate(), today), record.paymentTermBasis(), record.paymentTermDays(),
			record.invoiceDate(), record.closedAt(), record.closedBy(), record.updatedAt(), record.updatedBy(), record.version(), latest);
	}
}
