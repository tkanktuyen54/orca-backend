package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.DepositLevel;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidMonthSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidSupplierRefDto;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;

/**
 * Overview, month periods and the export report (UC12.05.01, D2, D3, D10, D14, D21, D22). One calculation feeds the API and the
 * workbook: {@code year} filters {@code summary} and {@code months}; {@code deposit} covers every period of the supplier.
 */
@Service
public class PostpaidOverviewService {

	private static final Pattern MONTH = Pattern.compile("\\d{4}-\\d{2}");

	private final PostpaidLedgerService ledgers;
	private final PostpaidTime time;
	private final int depositThresholdPercent;

	public PostpaidOverviewService(PostpaidLedgerService ledgers, PostpaidTime time, PostpaidProperties properties) {
		this.ledgers = ledgers;
		this.time = time;
		this.depositThresholdPercent = properties.depositThresholdPercent();
	}

	/** {@code year} defaults to the current year; a later year is 400 {@code YearInvalid}. */
	@Transactional(readOnly = true)
	public Overview overview(long supplierId, PostpaidFlow flow, Integer year) {
		return overview(ledgers.load(supplierId, flow), flow, year);
	}

	/** Month summary and its periods by start date, the open period last; a malformed or future month is 400 {@code MonthInvalid}. */
	@Transactional(readOnly = true)
	public MonthPeriods monthPeriods(long supplierId, PostpaidFlow flow, String month, PostpaidActor actor) {
		var ledger = ledgers.load(supplierId, flow);
		var selected = parseMonth(month, ledger.today());
		return new MonthPeriods(ledgers.month(ledger, selected), periods(ledger, selected, actor));
	}

	/** Overview of the year with the periods of every listed month, in the same order as the API (D11, K11). */
	@Transactional(readOnly = true)
	public Report report(long supplierId, PostpaidFlow flow, int year, PostpaidActor actor) {
		Instant exportedAt = time.now();
		var ledger = ledgers.load(supplierId, flow);
		var overview = overview(ledger, flow, year);
		Map<YearMonth, List<PostpaidPeriodSummaryDto>> periods = new LinkedHashMap<>();
		overview.months().forEach(month -> periods.put(month.month(), periods(ledger, month.month(), actor)));
		return new Report(overview, periods, exportedAt);
	}

	private Overview overview(PostpaidLedger ledger, PostpaidFlow flow, Integer year) {
		int selected = year == null ? ledger.today().getYear() : year;
		if (selected < 1) {
			throw PostpaidException.of(PostpaidError.YEAR_INVALID);
		}
		var months = ledgers.months(ledger, selected);
		var supplier = ledger.supplier();
		return new Overview(flow, selected, ledger.today(), supplier.ref(), summary(ledger.closedPeriods(), selected),
			supplier.hasDeposit() ? deposit(supplier.depositAmount(), ledger.closedPeriods()) : null, months);
	}

	private List<PostpaidPeriodSummaryDto> periods(PostpaidLedger ledger, YearMonth month, PostpaidActor actor) {
		return ledger.periodsIn(month).stream().map(period -> ledgers.summary(ledger, period, actor)).toList();
	}

	/** Branch A (D14): closed periods whose period month falls in the year; the tentative open period is not counted. */
	private static Summary summary(List<Period> closed, int year) {
		var inYear = closed.stream().filter(period -> period.month().getYear() == year).toList();
		long total = inYear.stream().mapToLong(Period::totalAmount).sum();
		long paid = inYear.stream().mapToLong(Period::paidAmount).sum();
		return new Summary(total, paid, total - paid);
	}

	/** Branch B (D2, D21): unsettled closed periods of every year; {@code level} uses the unrounded ratio. */
	private Deposit deposit(long depositAmount, List<Period> closed) {
		long used = closed.stream().filter(period -> period.status() != PeriodStatus.SETTLED).mapToLong(Period::remainingAmount).sum();
		int usedPercent = PostpaidPeriodPolicy.percent(used, depositAmount);
		DepositLevel level;
		if (used > depositAmount) {
			level = DepositLevel.EXCEEDED;
		} else if (depositAmount > 0 && used * 100 >= depositAmount * depositThresholdPercent) {
			level = DepositLevel.WARNING;
		} else {
			level = DepositLevel.NORMAL;
		}
		int overdue = (int) closed.stream().filter(period -> period.status() == PeriodStatus.OVERDUE).count();
		return new Deposit(depositAmount, used, Math.max(0, depositAmount - used), Math.max(0, used - depositAmount), usedPercent,
			Math.max(0, 100 - usedPercent), Math.max(0, usedPercent - 100), depositThresholdPercent, level, overdue);
	}

	private static YearMonth parseMonth(String value, LocalDate today) {
		if (value == null || !MONTH.matcher(value).matches()) {
			throw PostpaidException.of(PostpaidError.MONTH_INVALID);
		}
		try {
			var month = YearMonth.parse(value);
			if (month.getYear() < 1 || month.isAfter(YearMonth.from(today))) {
				throw PostpaidException.of(PostpaidError.MONTH_INVALID);
			}
			return month;
		} catch (DateTimeParseException invalid) {
			throw PostpaidException.of(PostpaidError.MONTH_INVALID);
		}
	}

	public record Overview(PostpaidFlow flow, int year, LocalDate today, PostpaidSupplierRefDto supplier, Summary summary,
		Deposit deposit, List<PostpaidMonthSummaryDto> months) {
	}

	public record Summary(long totalDebtAmount, long paidAmount, long remainingAmount) {
	}

	public record Deposit(long depositAmount, long usedAmount, long remainingAmount, long exceededAmount, int usedPercent,
		int remainingPercent, int exceededPercent, int thresholdPercent, DepositLevel level, int overduePeriodCount) {
	}

	public record MonthPeriods(PostpaidMonthSummaryDto month, List<PostpaidPeriodSummaryDto> periods) {
	}

	/** Data of one export: the overview of {@code year}, the periods of each listed month and the export instant. */
	public record Report(Overview overview, Map<YearMonth, List<PostpaidPeriodSummaryDto>> periods, Instant exportedAt) {
	}
}
