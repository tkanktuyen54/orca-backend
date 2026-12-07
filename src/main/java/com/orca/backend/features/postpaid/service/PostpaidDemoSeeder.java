package com.orca.backend.features.postpaid.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PaymentType;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.response.PostpaidDemoResetResponse;
import com.orca.backend.features.postpaid.repository.PostpaidDemoRepository;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository.NewDocument;
import com.orca.backend.features.postpaid.repository.PostpaidEmployeeRepository;
import com.orca.backend.features.postpaid.repository.PostpaidEmployeeRepository.EmployeeRecord;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.NewPayment;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.NewPeriod;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository.NewPurchaseOrder;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;

/**
 * Demo data of the contract's Seed section, with dates relative to {@code T = today} of the clock at seed time. Every seeded
 * instant keeps its business date in {@code orca.postpaid.zone}, is never after {@code now}, and rows are inserted in time
 * order so {@code id} follows time (K5).
 */
@Service
public class PostpaidDemoSeeder implements ApplicationRunner {

	private static final byte[] PDF = "%PDF-1.4\n% Orca postpaid demo statement\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
	private static final List<EmployeeRecord> EMPLOYEES = List.of(new EmployeeRecord(1, "NV-DM-01", "Nguyễn Văn An", null),
		new EmployeeRecord(2, "NV-DM-02", "Trần Thị Bình", null), new EmployeeRecord(3, "NV-DM-03", "Lê Minh Châu", null));
	private static final List<SupplierPlan> PLAN = List.of(
		new SupplierPlan(supplier(1, "NCC-TS-01", "Petrolimex Cầu Giấy", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_POSTPAID, null, PaymentTermBasis.CLOSING_DATE, 15),
			List.of(
				period(-400, orders(-410, 12, -405, 13, -400, 15), payments(-395, 15, PaymentType.PARTIAL, -390, 25, PaymentType.FULL), 0),
				period(-70, orders(-75, 10, -72, 8, -70, 12), payments(-60, 30, PaymentType.FULL), 0),
				period(-45, orders(-50, 10, -47, 15), List.of(), 0),
				period(-30, orders(-40, 20, -35, 18, -31, 12), payments(-20, 20, PaymentType.PARTIAL), 0),
				period(-12, orders(-25, 15, -20, 10, -15, 13, -12, 12),
					payments(-8, 10, PaymentType.PARTIAL, -4, 15, PaymentType.PARTIAL), 0),
				period(-3, orders(-8, 10, -5, 8, -3, 7), List.of(), 2)),
			orders(-2, 4, -1, 5, 0, 6)),
		new SupplierPlan(supplier(2, "NCC-TS-02", "PV Oil Hà Nội", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_POSTPAID, 100_000_000L, PaymentTermBasis.MONTH_END, 10),
			List.of(
				period(-95, orders(-100, 30, -97, 30), payments(-85, 60, PaymentType.FULL), 0),
				period(-50, orders(-60, 35, -55, 20, -50, 15), payments(-40, 20, PaymentType.PARTIAL), 0),
				period(-45, orders(-48, 30, -45, 25), List.of(), 0)),
			orders(-20, 5, -12, 6, -6, 7, 0, 8)),
		new SupplierPlan(supplier(3, "NCC-TS-03", "Xăng dầu Long Biên", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_POSTPAID, 200_000_000L, PaymentTermBasis.INVOICE_DATE, 7),
			List.of(
				period(-30, orders(-35, 20, -32, 20), payments(-25, 40, PaymentType.FULL), 0),
				period(-5, orders(-12, 25, -8, 15, -5, 10), List.of(), 0)),
			orders(-3, 3, -1, 4)),
		new SupplierPlan(supplier(4, "NCC-TS-04", "Xăng dầu Mipec", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_POSTPAID, null, PaymentTermBasis.CLOSING_DATE, 30), List.of(), List.of()),
		new SupplierPlan(supplier(5, "NCC-TS-05", "Cấp dầu Sóc Sơn", PostpaidSupplierRepository.TYPE_EXTERNAL_SUPPLY,
			PostpaidSupplierRepository.METHOD_POSTPAID, null, null, null), List.of(), List.of()),
		new SupplierPlan(supplier(6, "NCC-TS-06", "Petrolimex Trả trước", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_PREPAID, null, null, null), List.of(), List.of()));
	private static final LocalTime FIRST_ORDER_TIME = LocalTime.of(8, 0);
	private static final LocalTime DOCUMENT_TIME = LocalTime.of(9, 30);
	private static final LocalTime CLOSING_TIME = LocalTime.of(10, 0);
	private static final LocalTime PAYMENT_TIME = LocalTime.of(14, 0);

	private final PostpaidDemoRepository demo;
	private final PostpaidSupplierRepository suppliers;
	private final PostpaidEmployeeRepository employees;
	private final PostpaidPurchaseOrderRepository purchaseOrders;
	private final PostpaidPeriodRepository periods;
	private final PostpaidPaymentRepository payments;
	private final PostpaidDocumentRepository documents;
	private final PostpaidActivityService activities;
	private final PostpaidNotificationService notifications;
	private final PostpaidNotificationRepository notificationRows;
	private final PostpaidTime time;
	private final PostpaidProperties properties;
	private final TransactionTemplate transaction;

	public PostpaidDemoSeeder(PostpaidDemoRepository demo, PostpaidSupplierRepository suppliers, PostpaidEmployeeRepository employees,
		PostpaidPurchaseOrderRepository purchaseOrders, PostpaidPeriodRepository periods, PostpaidPaymentRepository payments,
		PostpaidDocumentRepository documents, PostpaidActivityService activities, PostpaidNotificationService notifications,
		PostpaidNotificationRepository notificationRows, PostpaidTime time, PostpaidProperties properties,
		PlatformTransactionManager transactionManager) {
		this.demo = demo;
		this.suppliers = suppliers;
		this.employees = employees;
		this.purchaseOrders = purchaseOrders;
		this.periods = periods;
		this.payments = payments;
		this.documents = documents;
		this.activities = activities;
		this.notifications = notifications;
		this.notificationRows = notificationRows;
		this.time = time;
		this.properties = properties;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/** Seeds at startup when {@code orca.postpaid.demo.seed-enabled} is on and {@code postpaid_supplier} is empty. */
	@Override
	public void run(ApplicationArguments args) {
		if (properties.demo().seedEnabled()) {
			transaction.executeWithoutResult(_ -> {
				if (demo.supplierCount() == 0) {
					seed();
				}
			});
		}
	}

	/** Deletes every {@code postpaid_*} row and seeds again with the current clock, in one transaction. */
	public PostpaidDemoResetResponse reset() {
		return transaction.execute(_ -> {
			demo.deleteAll();
			return seed();
		});
	}

	private PostpaidDemoResetResponse seed() {
		Instant now = time.now();
		LocalDate today = time.dateOf(now);
		PLAN.forEach(plan -> suppliers.insert(plan.supplier()));
		EMPLOYEES.forEach(employees::insert);

		List<PlannedOrder> plannedOrders = new ArrayList<>();
		for (var plan : PLAN) {
			Map<Integer, Integer> perDay = new HashMap<>();
			for (int index = 0; index <= plan.periods().size(); index++) {
				var orders = index < plan.periods().size() ? plan.periods().get(index).orders() : plan.openOrders();
				for (var order : orders) {
					int slot = perDay.merge(order.day(), 1, Integer::sum) - 1;
					plannedOrders.add(new PlannedOrder(plan.supplier().id(), index, order,
						at(today.plusDays(order.day()), FIRST_ORDER_TIME.plusMinutes(17L * slot), now)));
				}
			}
		}
		plannedOrders.sort(Comparator.comparing(PlannedOrder::orderedAt));
		Map<String, List<Long>> orderIds = new HashMap<>();
		for (int index = 0; index < plannedOrders.size(); index++) {
			var order = plannedOrders.get(index);
			long id = purchaseOrders.insert(new NewPurchaseOrder(order.supplierId(), "PO-DM-%04d".formatted(index + 1), order.orderedAt(),
				EMPLOYEES.get(index % EMPLOYEES.size()).id(), order.spec().amount()));
			orderIds.computeIfAbsent(key(order.supplierId(), order.periodIndex()), _ -> new ArrayList<>()).add(id);
		}

		List<PlannedPeriod> plannedPeriods = new ArrayList<>();
		for (var plan : PLAN) {
			LocalDate start = null;
			for (int index = 0; index < plan.periods().size(); index++) {
				var spec = plan.periods().get(index);
				if (start == null) {
					start = today.plusDays(spec.orders().stream().mapToInt(OrderSpec::day).min().orElseThrow());
				}
				LocalDate end = today.plusDays(spec.end());
				plannedPeriods.add(new PlannedPeriod(plan.supplier(), index, spec, start, end, at(end.plusDays(1), CLOSING_TIME, now)));
				start = end.plusDays(1);
			}
		}
		plannedPeriods.sort(Comparator.comparing(PlannedPeriod::closedAt));

		List<Event> events = new ArrayList<>();
		List<PlannedDocument> plannedDocuments = new ArrayList<>();
		List<PlannedPayment> plannedPayments = new ArrayList<>();
		for (var planned : plannedPeriods) {
			var supplier = planned.supplier();
			long total = planned.spec().orders().stream().mapToLong(OrderSpec::amount).sum();
			long periodId = periods.insert(new NewPeriod(supplier.id(), PostpaidFlow.PURCHASE, planned.start(), planned.end(), total,
				PostpaidDueDateCalculator.dueDate(supplier.paymentTermBasis(), supplier.paymentTermDays(), planned.end(), null),
				supplier.paymentTermBasis(), supplier.paymentTermDays(), null, PostpaidActorResolver.CLOSER.id(), planned.closedAt()));
			purchaseOrders.assign(periodId, orderIds.get(key(supplier.id(), planned.index())));
			events.add(new Event(planned.closedAt(), periodId, supplier, MutationAction.CLOSE, 0, 0));
			for (int document = 0; document < planned.spec().documents(); document++) {
				plannedDocuments.add(new PlannedDocument(periodId, "bang-ke-%s-%d.pdf".formatted(supplier.code(), document + 1),
					min(at(planned.end().plusDays(1), DOCUMENT_TIME.plusMinutes(5L * document), now), planned.closedAt())));
			}
			int no = 0;
			for (var payment : planned.spec().payments()) {
				Instant paidAt = at(today.plusDays(payment.day()), PAYMENT_TIME, now);
				plannedPayments.add(new PlannedPayment(periodId, supplier, ++no, payment, paidAt, min(paidAt.plusSeconds(300), now)));
			}
		}
		plannedDocuments.sort(Comparator.comparing(PlannedDocument::uploadedAt));
		for (var document : plannedDocuments) {
			documents.attach(documents.insert(new NewDocument(PostpaidActorResolver.CLOSER.id(), document.fileName(), "application/pdf",
				PDF, document.uploadedAt())), document.periodId());
		}
		plannedPayments.sort(Comparator.comparing(PlannedPayment::recordedAt));
		for (var payment : plannedPayments) {
			payments.insert(new NewPayment(payment.periodId(), payment.no(), payment.spec().type(), payment.spec().amount(),
				payment.paidAt(), PostpaidActorResolver.PAYER.id(), payment.recordedAt()));
			events.add(new Event(payment.recordedAt(), payment.periodId(), payment.supplier(), MutationAction.RECORD_PAYMENT, payment.no(),
				payment.spec().amount()));
		}

		events.sort(Comparator.comparing(Event::at));
		for (var event : events) {
			var period = periods.findById(event.periodId()).orElseThrow();
			if (event.action() == MutationAction.CLOSE) {
				activities.recordClosing(event.action(), period, PostpaidActorResolver.CLOSER, event.at());
				notifications.notify(event.action(), event.supplier(), period, PostpaidActorResolver.CLOSER, event.at());
			} else {
				activities.recordPayment(event.action(), period, event.paymentNo(), event.amount(), PostpaidActorResolver.PAYER,
					event.at());
				notifications.notify(event.action(), event.supplier(), period, PostpaidActorResolver.PAYER, event.at());
			}
		}
		notificationRows.markAllRead();
		return new PostpaidDemoResetResponse(now, today);
	}

	/** {@code date} at {@code timeOfDay} in the business zone, never after {@code now}; the business date is kept. */
	private Instant at(LocalDate date, LocalTime timeOfDay, Instant now) {
		return min(date.atTime(timeOfDay).atZone(time.zone()).toInstant(), now);
	}

	private static Instant min(Instant left, Instant right) {
		return left.isAfter(right) ? right : left;
	}

	private static String key(long supplierId, int periodIndex) {
		return supplierId + ":" + periodIndex;
	}

	private static SupplierRecord supplier(long id, String code, String name, String type, String method, Long deposit,
		PaymentTermBasis basis, Integer days) {
		return new SupplierRecord(id, code, name, PostpaidActorResolver.BRANCH_CODE, type, method, deposit, basis, days, 1);
	}

	private static PeriodSpec period(int end, List<OrderSpec> orders, List<PaymentSpec> payments, int documents) {
		return new PeriodSpec(end, orders, payments, documents);
	}

	/** Pairs of day offset and amount in millions of VND. */
	private static List<OrderSpec> orders(int... dayAndMillions) {
		List<OrderSpec> orders = new ArrayList<>();
		for (int index = 0; index < dayAndMillions.length; index += 2) {
			orders.add(new OrderSpec(dayAndMillions[index], dayAndMillions[index + 1] * 1_000_000L));
		}
		return orders;
	}

	/** Triples of day offset, amount in millions of VND and type. */
	private static List<PaymentSpec> payments(Object... dayMillionsType) {
		List<PaymentSpec> payments = new ArrayList<>();
		for (int index = 0; index < dayMillionsType.length; index += 3) {
			payments.add(new PaymentSpec((int) dayMillionsType[index], (int) dayMillionsType[index + 1] * 1_000_000L,
				(PaymentType) dayMillionsType[index + 2]));
		}
		return payments;
	}

	private record OrderSpec(int day, long amount) {
	}

	private record PaymentSpec(int day, long amount, PaymentType type) {
	}

	private record PeriodSpec(int end, List<OrderSpec> orders, List<PaymentSpec> payments, int documents) {
	}

	private record SupplierPlan(SupplierRecord supplier, List<PeriodSpec> periods, List<OrderSpec> openOrders) {
	}

	private record PlannedOrder(long supplierId, int periodIndex, OrderSpec spec, Instant orderedAt) {
	}

	private record PlannedPeriod(SupplierRecord supplier, int index, PeriodSpec spec, LocalDate start, LocalDate end,
		Instant closedAt) {
	}

	private record PlannedDocument(long periodId, String fileName, Instant uploadedAt) {
	}

	private record PlannedPayment(long periodId, SupplierRecord supplier, int no, PaymentSpec spec, Instant paidAt,
		Instant recordedAt) {
	}

	private record Event(Instant at, long periodId, SupplierRecord supplier, MutationAction action, int paymentNo, long amount) {
	}
}
