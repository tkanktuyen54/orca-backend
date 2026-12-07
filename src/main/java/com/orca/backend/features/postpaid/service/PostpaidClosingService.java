package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PostpaidDocumentDto;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidPurchaseOrderDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidMutationResponse;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository.DocumentRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.ClosingUpdate;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.NewPeriod;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository.PurchaseOrderRecord;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;

/**
 * Closing and re-closing of a supplier's debt (UC12.05.03, D8, K8). Previews only read. Saves run in {@code READ_COMMITTED},
 * lock the supplier, then the period (the order payments use too), check in contract order (state guard, {@code version}, end
 * date, purchase orders, documents) on data read after the locks and write orders, period, documents, ledger version, history
 * and notifications in one transaction.
 */
@Service
public class PostpaidClosingService {

	public static final String MODE_CREATE = "create";
	public static final String MODE_UPDATE = "update";
	public static final String CLOSED_MESSAGE = "Đã chốt công nợ thành công.";
	public static final String UPDATED_MESSAGE = "Đã cập nhật kỳ chốt công nợ thành công.";
	private static final Comparator<PurchaseOrderRecord> ORDER = Comparator.comparing(PurchaseOrderRecord::orderedAt)
		.thenComparing(PurchaseOrderRecord::code);

	private final PostpaidLedgerService ledgers;
	private final PostpaidPeriodRepository periods;
	private final PostpaidPurchaseOrderRepository purchaseOrders;
	private final PostpaidSupplierRepository suppliers;
	private final PostpaidDocumentRepository documentRows;
	private final PostpaidDocumentService documents;
	private final PostpaidActivityService activities;
	private final PostpaidNotificationService notifications;
	private final PostpaidTime time;

	public PostpaidClosingService(PostpaidLedgerService ledgers, PostpaidPeriodRepository periods,
		PostpaidPurchaseOrderRepository purchaseOrders, PostpaidSupplierRepository suppliers, PostpaidDocumentRepository documentRows,
		PostpaidDocumentService documents, PostpaidActivityService activities, PostpaidNotificationService notifications,
		PostpaidTime time) {
		this.ledgers = ledgers;
		this.periods = periods;
		this.purchaseOrders = purchaseOrders;
		this.suppliers = suppliers;
		this.documentRows = documentRows;
		this.documents = documents;
		this.activities = activities;
		this.notifications = notifications;
		this.time = time;
	}

	/** Create preview; {@code endDate} defaults to {@code today}. A range without orders is still a valid preview (K8). */
	@Transactional(readOnly = true)
	public ClosingPreview previewCreate(long supplierId, PostpaidFlow flow, LocalDate endDate) {
		var ledger = ledgers.load(supplierId, flow);
		var open = requireClosable(ledger);
		LocalDate end = endDate == null ? ledger.today() : endDate;
		requireEndDate(open.startDate(), end, ledger.today());
		var supplier = ledger.supplier();
		return preview(MODE_CREATE, null, supplier, ledger.ledgerVersion(), open.startDate(), end, ledger.today(),
			supplier.paymentTermBasis(), termDays(supplier), null, unclosedOrders(supplier.id(), open.startDate(), end), List.of());
	}

	/** Update preview of the latest closed period without payments; {@code endDate} defaults to its current end date. */
	@Transactional(readOnly = true)
	public ClosingPreview previewUpdate(long periodId, LocalDate endDate) {
		var ledger = ledgers.loadForPeriod(periodId);
		var period = requireEditable(ledger, periodId);
		LocalDate end = endDate == null ? period.endDate() : endDate;
		requireEndDate(period.startDate(), end, ledger.today());
		var supplier = ledger.supplier();
		return preview(MODE_UPDATE, periodId, supplier, period.version(), period.startDate(), end, ledger.today(),
			supplier.paymentTermBasis(), termDays(supplier), period.invoiceDate(), periodOrders(supplier.id(), periodId,
				period.startDate(), end),
			documentRows.findByPeriod(periodId).stream().map(DocumentRecord::toDto).toList());
	}

	/** Closes the open period up to {@code endDate}; the new period starts at {@code version = 1}. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PostpaidMutationResponse create(PostpaidActor actor, long supplierId, PostpaidFlow flow, int version, LocalDate endDate,
		List<Long> documentIds) {
		var supplier = ledgers.lockSupplier(supplierId, flow);
		var ledger = ledgers.load(supplier);
		var open = requireClosable(ledger);
		PostpaidPeriodPolicy.requireVersion(version, supplier.ledgerVersion());
		LocalDate today = ledger.today();
		LocalDate end = requireEndDate(open.startDate(), endDate, today);
		var orders = requireOrders(unclosedOrders(supplierId, open.startDate(), end));
		Instant now = time.now();
		var attachment = documents.prepare(actor, documentIds, List.of(), now);

		long total = total(orders);
		long periodId = periods.insert(new NewPeriod(supplierId, flow, open.startDate(), end, total,
			PostpaidDueDateCalculator.dueDate(supplier.paymentTermBasis(), termDays(supplier), end, null), supplier.paymentTermBasis(),
			termDays(supplier), null, actor.id(), now));
		assignAll(periodId, orders);
		documents.apply(periodId, attachment);
		bumpLedger(supplier);
		var period = periods.findById(periodId).orElseThrow();
		activities.recordClosing(MutationAction.CLOSE, period, actor, now);
		notifications.notify(MutationAction.CLOSE, supplier, period, actor, now);
		return ledgers.mutation(periodId, actor, List.of(YearMonth.from(end), YearMonth.from(today)), CLOSED_MESSAGE);
	}

	/**
	 * Re-closes the latest closed period: orders after the new end date return to the open period, unclosed orders up to it join,
	 * {@code documentIds} replaces the attached list. {@code closedAt} and {@code closedBy} stay; {@code updatedAt/By} change.
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PostpaidMutationResponse update(PostpaidActor actor, long periodId, int version, LocalDate endDate, List<Long> documentIds) {
		var locked = ledgers.lockSupplierAndPeriod(periodId);
		var supplier = locked.supplier();
		var record = locked.period();
		var ledger = ledgers.load(supplier);
		requireEditable(ledger, periodId);
		PostpaidPeriodPolicy.requireVersion(version, record.version());
		LocalDate today = ledger.today();
		LocalDate end = requireEndDate(record.startDate(), endDate, today);
		var orders = requireOrders(periodOrders(supplier.id(), periodId, record.startDate(), end));
		Instant now = time.now();
		var current = documentRows.findByPeriod(periodId).stream().map(DocumentRecord::id).toList();
		var attachment = documents.prepare(actor, documentIds, current, now);

		purchaseOrders.releaseFrom(periodId, time.startOf(end.plusDays(1)));
		assignAll(periodId, orders.stream().filter(order -> order.periodId() == null).toList());
		var basis = supplier.paymentTermBasis();
		int days = termDays(supplier);
		if (!periods.update(periodId, version, new ClosingUpdate(end, total(orders),
			PostpaidDueDateCalculator.dueDate(basis, days, end, record.invoiceDate()), basis, days, record.invoiceDate(), actor.id(),
			now))) {
			throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
		}
		documents.apply(periodId, attachment);
		bumpLedger(supplier);
		var period = periods.findById(periodId).orElseThrow();
		activities.recordClosing(MutationAction.UPDATE_CLOSING, period, actor, now);
		notifications.notify(MutationAction.UPDATE_CLOSING, supplier, period, actor, now);
		return ledgers.mutation(periodId, actor, List.of(record.month(), YearMonth.from(end), YearMonth.from(today)), UPDATED_MESSAGE);
	}

	/** K8: closing needs an open period with orders; it is checked before {@code version}. */
	private static Period requireClosable(PostpaidLedger ledger) {
		return ledger.open().filter(period -> period.purchaseOrderCount() > 0)
			.orElseThrow(() -> PostpaidException.of(PostpaidError.NOTHING_TO_CLOSE));
	}

	private static Period requireEditable(PostpaidLedger ledger, long periodId) {
		var period = ledger.find(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND));
		if (!PostpaidPeriodPolicy.editable(period.state())) {
			throw PostpaidException.of(PostpaidError.PERIOD_NOT_EDITABLE);
		}
		return period;
	}

	/** D8: {@code startDate ≤ endDate ≤ today}; errors carry {@code startDate} and {@code maxEndDate}. */
	private static LocalDate requireEndDate(LocalDate startDate, LocalDate endDate, LocalDate today) {
		Map<String, String> metadata = Map.of("startDate", startDate.toString(), "maxEndDate", today.toString());
		if (endDate == null) {
			throw PostpaidException.of(PostpaidError.END_DATE_REQUIRED, metadata);
		}
		if (endDate.isBefore(startDate)) {
			throw PostpaidException.of(PostpaidError.END_DATE_BEFORE_START_DATE, metadata);
		}
		if (endDate.isAfter(today)) {
			throw PostpaidException.of(PostpaidError.END_DATE_AFTER_TODAY, metadata);
		}
		return endDate;
	}

	private static List<PurchaseOrderRecord> requireOrders(List<PurchaseOrderRecord> orders) {
		if (orders.isEmpty()) {
			throw PostpaidException.of(PostpaidError.NO_PURCHASE_ORDERS);
		}
		return orders;
	}

	private List<PurchaseOrderRecord> unclosedOrders(long supplierId, LocalDate startDate, LocalDate endDate) {
		return purchaseOrders.findUnclosed(supplierId, time.startOf(startDate), time.startOf(endDate.plusDays(1)));
	}

	/** Orders of the period plus unclosed orders, all placed in {@code [startDate, endDate]}, by {@code orderedAt} then code. */
	private List<PurchaseOrderRecord> periodOrders(long supplierId, long periodId, LocalDate startDate, LocalDate endDate) {
		var end = time.startOf(endDate.plusDays(1));
		List<PurchaseOrderRecord> orders = new ArrayList<>(
			purchaseOrders.findByPeriod(periodId).stream().filter(order -> order.orderedAt().isBefore(end)).toList());
		orders.addAll(unclosedOrders(supplierId, startDate, endDate));
		orders.sort(ORDER);
		return orders;
	}

	private void assignAll(long periodId, List<PurchaseOrderRecord> orders) {
		if (purchaseOrders.assign(periodId, orders.stream().map(PurchaseOrderRecord::id).toList()) != orders.size()) {
			throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
		}
	}

	private void bumpLedger(SupplierRecord supplier) {
		if (!suppliers.bumpLedgerVersion(supplier.id(), supplier.ledgerVersion())) {
			throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
		}
	}

	private static ClosingPreview preview(String mode, Long periodId, SupplierRecord supplier, int version, LocalDate startDate,
		LocalDate endDate, LocalDate today, PaymentTermBasis basis, int days, LocalDate invoiceDate, List<PurchaseOrderRecord> orders,
		List<PostpaidDocumentDto> documents) {
		return new ClosingPreview(mode, periodId, supplier.id(), PostpaidFlow.PURCHASE, version, startDate, endDate, startDate, today,
			basis, days, invoiceDate, PostpaidDueDateCalculator.dueDate(basis, days, endDate, invoiceDate),
			orders.stream().map(PurchaseOrderRecord::toDto).toList(), orders.size(), total(orders), documents);
	}

	private static long total(List<PurchaseOrderRecord> orders) {
		return orders.stream().mapToLong(PurchaseOrderRecord::amount).sum();
	}

	private static int termDays(SupplierRecord supplier) {
		return supplier.paymentTermDays() == null ? 0 : supplier.paymentTermDays();
	}

	/** {@code ClosingPreview} of the contract; {@code documents} are the attached statements in {@code update} mode. */
	public record ClosingPreview(String mode, Long periodId, long supplierId, PostpaidFlow flow, int version, LocalDate startDate,
		LocalDate endDate, LocalDate minEndDate, LocalDate maxEndDate, PaymentTermBasis paymentTermBasis, int paymentTermDays,
		LocalDate invoiceDate, LocalDate dueDate, List<PostpaidPurchaseOrderDto> purchaseOrders, int purchaseOrderCount,
		long totalAmount, List<PostpaidDocumentDto> documents) {
	}
}
