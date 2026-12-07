package com.orca.backend.features.postpaid.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotNull;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PaymentType;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.response.PostpaidMutationResponse;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.NewPayment;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.PaymentRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPaymentRepository.PaymentUpdate;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;
import com.orca.backend.features.postpaid.service.PostpaidLedgerService.LockedPeriod;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Payment summary, recording and editing of the latest payment (M11, UC12.05.04). */
@Service
public class PostpaidPaymentService {

	public static final String RECORDED = "Đã ghi nhận thanh toán thành công.";
	public static final String UPDATED = "Đã cập nhật ghi nhận thanh toán thành công.";
	/** Largest integer a JSON/TypeScript client holds exactly (K7). */
	static final BigDecimal MAX_SAFE_AMOUNT = BigDecimal.valueOf(9_007_199_254_740_991L);

	private final PostpaidLedgerService ledgers;
	private final PostpaidPeriodRepository periods;
	private final PostpaidPaymentRepository payments;
	private final PostpaidActivityService activities;
	private final PostpaidNotificationService notifications;
	private final PostpaidTime time;

	public PostpaidPaymentService(PostpaidLedgerService ledgers, PostpaidPeriodRepository periods, PostpaidPaymentRepository payments,
		PostpaidActivityService activities, PostpaidNotificationService notifications, PostpaidTime time) {
		this.ledgers = ledgers;
		this.periods = periods;
		this.payments = payments;
		this.activities = activities;
		this.notifications = notifications;
		this.time = time;
	}

	/** Create mode without {@code paymentId}, update mode of that payment otherwise; guards as on save, without {@code version}. */
	@Transactional(readOnly = true)
	public PaymentSummary summary(long periodId, Long paymentId) {
		var period = closedPeriod(periodId);
		if (paymentId == null) {
			requirePayable(period);
			return new PaymentSummary("create", periodId, period.version(), period.startDate(), period.endDate(), period.totalAmount(),
				period.paidAmount(), period.remainingAmount(), PaymentType.PARTIAL, time.now(), null);
		}
		var payment = requireLatestPayment(periodId, paymentId);
		long paidBefore = period.paidAmount() - payment.amount();
		return new PaymentSummary("update", periodId, period.version(), period.startDate(), period.endDate(), period.totalAmount(),
			paidBefore, period.totalAmount() - paidBefore, PaymentType.PARTIAL, payment.paidAt(),
			new SummaryPayment(payment.id(), payment.no(), payment.type(), payment.amount(), payment.paidAt()));
	}

	/** Locks the supplier, then the period, like closings ({@link PostpaidLedgerService#lockSupplierAndPeriod}). */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PostpaidMutationResponse record(long periodId, PaymentRequest request, PostpaidActor actor) {
		var locked = ledgers.lockSupplierAndPeriod(periodId);
		var record = locked.period();
		var period = closedPeriod(locked);
		requirePayable(period);
		PostpaidPeriodPolicy.requireVersion(request.version(), record.version());
		var input = validate(request, period.remainingAmount());
		Instant now = time.now();
		int no = period.paymentCount() + 1;
		payments.insert(new NewPayment(periodId, no, input.type(), input.amount(), input.paidAt(), actor.id(), now));
		return saved(MutationAction.RECORD_PAYMENT, locked, no, input.amount(), actor, now, RECORDED);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PostpaidMutationResponse update(long periodId, long paymentId, PaymentRequest request, PostpaidActor actor) {
		var locked = ledgers.lockSupplierAndPeriod(periodId);
		var record = locked.period();
		var period = closedPeriod(locked);
		var payment = requireLatestPayment(periodId, paymentId);
		PostpaidPeriodPolicy.requireVersion(request.version(), record.version());
		var input = validate(request, period.totalAmount() - (period.paidAmount() - payment.amount()));
		Instant now = time.now();
		payments.update(paymentId, new PaymentUpdate(input.type(), input.amount(), input.paidAt(), actor.id(), now));
		return saved(MutationAction.UPDATE_PAYMENT, locked, payment.no(), input.amount(), actor, now, UPDATED);
	}

	private PostpaidMutationResponse saved(MutationAction action, LockedPeriod locked, int no, long amount, PostpaidActor actor,
		Instant now, String message) {
		var record = locked.period();
		if (!periods.bumpVersion(record.id(), record.version())) {
			throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
		}
		activities.recordPayment(action, record, no, amount, actor, now);
		notifications.notify(action, locked.supplier(), record, actor, now);
		return ledgers.mutation(record.id(), actor, List.of(record.month()), message);
	}

	private Period closedPeriod(long periodId) {
		return ledgers.loadForPeriod(periodId).find(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND));
	}

	/** Ledger read after both locks, so {@code paymentCount}, totals, status and {@code version} include every earlier commit. */
	private Period closedPeriod(LockedPeriod locked) {
		long periodId = locked.period().id();
		return ledgers.load(locked.supplier()).find(periodId).orElseThrow(() -> PostpaidException.of(PostpaidError.PERIOD_NOT_FOUND));
	}

	private static void requirePayable(Period period) {
		if (period.status() == PeriodStatus.SETTLED) {
			throw PostpaidException.of(PostpaidError.PERIOD_NOT_PAYABLE);
		}
	}

	/** 404 when the payment does not exist or belongs to another period, 409 when it is not the latest one (K8). */
	private PaymentRecord requireLatestPayment(long periodId, long paymentId) {
		var payment = payments.findById(paymentId).filter(found -> found.periodId() == periodId)
			.orElseThrow(() -> PostpaidException.of(PostpaidError.PAYMENT_NOT_FOUND));
		int latestNo = payments.findByPeriod(periodId).stream().mapToInt(PaymentRecord::no).max().orElse(0);
		if (payment.no() != latestNo) {
			throw PostpaidException.of(PostpaidError.PAYMENT_NOT_EDITABLE);
		}
		return payment;
	}

	/** Step 7 of the check order: {@code type}, {@code amount} and {@code paidAt}; several field errors become one response. */
	private ValidPayment validate(PaymentRequest request, long remainingAmount) {
		List<PostpaidException> errors = new ArrayList<>();
		PaymentType type = null;
		if (request.type() == null || request.type().isBlank()) {
			errors.add(PostpaidException.of(PostpaidError.PAYMENT_TYPE_REQUIRED));
		} else {
			type = parseType(request.type());
			if (type == null) {
				errors.add(PostpaidException.invalid("type", "Loại thanh toán không hợp lệ."));
			}
		}
		long amount = remainingAmount;
		if (type == PaymentType.PARTIAL) {
			var error = amountError(request.amount(), remainingAmount);
			if (error == null) {
				amount = request.amount().longValueExact();
			} else {
				errors.add(error);
			}
		}
		Instant paidAt = null;
		if (request.paidAt() == null || request.paidAt().isBlank()) {
			errors.add(PostpaidException.of(PostpaidError.PAID_AT_REQUIRED));
		} else {
			paidAt = parsePaidAt(request.paidAt());
			if (paidAt == null) {
				errors.add(PostpaidException.invalid("paidAt", "Thời gian thanh toán không hợp lệ."));
			} else if (paidAt.isAfter(time.now())) {
				errors.add(PostpaidException.of(PostpaidError.PAID_AT_IN_FUTURE));
			}
		}
		if (!errors.isEmpty()) {
			throw PostpaidException.fields(errors);
		}
		return new ValidPayment(type, amount, paidAt);
	}

	/** K7: missing, then fraction or outside the safe integer range, then not positive, then above the remaining amount. */
	static PostpaidException amountError(BigDecimal amount, long remainingAmount) {
		if (amount == null) {
			return PostpaidException.of(PostpaidError.AMOUNT_REQUIRED);
		}
		if (amount.abs().compareTo(MAX_SAFE_AMOUNT) > 0 || amount.signum() != 0 && amount.stripTrailingZeros().scale() > 0) {
			return PostpaidException.of(PostpaidError.AMOUNT_INVALID);
		}
		if (amount.signum() <= 0) {
			return PostpaidException.of(PostpaidError.AMOUNT_NOT_POSITIVE);
		}
		if (amount.compareTo(BigDecimal.valueOf(remainingAmount)) > 0) {
			return PostpaidException.of(PostpaidError.AMOUNT_EXCEEDS_REMAINING, Map.of("remainingAmount", remainingAmount));
		}
		return null;
	}

	private static PaymentType parseType(String value) {
		for (var type : PaymentType.values()) {
			if (type.value().equals(value)) {
				return type;
			}
		}
		return null;
	}

	/** ISO 8601 with any offset, including {@code Z}; a local time without offset is invalid (K12). Kept to microseconds (K5). */
	private static Instant parsePaidAt(String value) {
		try {
			return OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().truncatedTo(ChronoUnit.MICROS);
		} catch (DateTimeParseException error) {
			return null;
		}
	}

	/**
	 * Body of POST and PUT payments. {@code amount} keeps its fraction as {@link BigDecimal} and only takes a JSON number (K7);
	 * {@code type} and {@code paidAt} are read as text so that their errors are field errors of step 7.
	 */
	public record PaymentRequest(@NotNull Integer version, String type, @JsonDeserialize(using = JsonNumber.class) BigDecimal amount,
		String paidAt) {
	}

	public record PaymentSummary(String mode, long periodId, int version, LocalDate startDate, LocalDate endDate, long totalAmount,
		long paidBeforeAmount, long remainingAmount, PaymentType defaultType, Instant defaultPaidAt, SummaryPayment payment) {
	}

	public record SummaryPayment(long id, int no, PaymentType type, long amount, Instant paidAt) {
	}

	private record ValidPayment(PaymentType type, long amount, Instant paidAt) {
	}

	/** Reads a JSON number without rounding; strings, booleans and other tokens are binding errors ({@code Validation.Failed}). */
	public static final class JsonNumber extends ValueDeserializer<BigDecimal> {

		@Override
		public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.currentToken().isNumeric()) {
				return (BigDecimal) context.handleUnexpectedToken(BigDecimal.class, parser);
			}
			return parser.getDecimalValue();
		}
	}
}
