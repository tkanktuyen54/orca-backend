package com.orca.backend.features.postpaid.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import com.orca.backend.features.postpaid.dto.MonthStatus;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidMonthSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodSummaryDto;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService.Deposit;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService.Report;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService.Summary;

/**
 * Synchronous {@code .xlsx} of {@code POST P/suppliers/{supplierId}/exports} (D11, D21, Common Rules 2.19): one sheet with the
 * sheet head, then one row per period in the order of {@code months} and {@code periods}. Cell formats follow K11.
 */
@Component
public class PostpaidWorkbookExporter {

	public static final String SHEET_NAME = "Công nợ trả sau";
	public static final List<String> HEADER = List.of("Tháng", "Trạng thái tháng", "Kỳ", "Trạng thái kỳ", "Ngày chốt",
		"Hạn thanh toán", "Số PO", "Tổng công nợ", "Đã thanh toán", "Còn lại");
	public static final String MONEY_FORMAT = "#,##0";
	public static final String TENTATIVE_SUFFIX = " (tạm tính)";
	public static final String NO_PERIOD = "—";
	private static final Map<MonthStatus, String> MONTH_LABELS = Map.of(MonthStatus.NO_TRANSACTION, "Không giao dịch",
		MonthStatus.OVERDUE, "Quá hạn", MonthStatus.IN_PROGRESS, "Đang diễn ra", MonthStatus.COMPLETED, "Hoàn tất");
	private static final Map<PeriodStatus, String> PERIOD_LABELS = Map.of(PeriodStatus.OPEN, "Chưa chốt", PeriodStatus.SETTLED,
		"Đã tất toán", PeriodStatus.OVERDUE, "Quá hạn", PeriodStatus.PARTIALLY_PAID, "Thanh toán một phần", PeriodStatus.UNPAID,
		"Chưa thanh toán");
	private static final Map<PostpaidFlow, String> FLOW_LABELS = Map.of(PostpaidFlow.PURCHASE, "Mua dầu");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
	private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM");
	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
	private static final int[] COLUMN_WIDTHS = {18, 18, 26, 22, 14, 16, 8, 16, 16, 16};

	private final PostpaidTime time;

	public PostpaidWorkbookExporter(PostpaidTime time) {
		this.time = time;
	}

	/** {@code cong-no-tra-sau-<supplierCode>-<year>.xlsx} (K12). */
	public static String fileName(String supplierCode, int year) {
		return "cong-no-tra-sau-" + supplierCode + "-" + year + ".xlsx";
	}

	public byte[] export(Report report) {
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			new Writer(workbook, workbook.createSheet(SHEET_NAME)).write(report);
			workbook.write(output);
			return output.toByteArray();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	private final class Writer {

		private final Sheet sheet;
		private final CellStyle money;
		private final CellStyle bold;
		private int next;

		Writer(XSSFWorkbook workbook, Sheet sheet) {
			this.sheet = sheet;
			this.money = workbook.createCellStyle();
			money.setDataFormat(workbook.createDataFormat().getFormat(MONEY_FORMAT));
			Font font = workbook.createFont();
			font.setBold(true);
			this.bold = workbook.createCellStyle();
			bold.setFont(font);
		}

		void write(Report report) {
			var overview = report.overview();
			text(row(), "Nhà cung cấp", overview.supplier().name());
			text(row(), "Luồng", FLOW_LABELS.get(overview.flow()));
			text(row(), "Năm", String.valueOf(overview.year()));
			text(row(), "Thời điểm xuất", dateTime(report.exportedAt()));
			next++;
			if (overview.deposit() == null) {
				summary(overview.summary());
			} else {
				deposit(overview.deposit());
			}
			next++;
			Row header = row();
			for (int column = 0; column < HEADER.size(); column++) {
				var cell = header.createCell(column);
				cell.setCellValue(HEADER.get(column));
				cell.setCellStyle(bold);
				sheet.setColumnWidth(column, COLUMN_WIDTHS[column] * 256);
			}
			sheet.createFreezePane(0, next);
			for (var month : overview.months()) {
				var periods = report.periods().getOrDefault(month.month(), List.of());
				if (periods.isEmpty()) {
					monthCells(month).createCell(2).setCellValue(NO_PERIOD);
				}
				periods.forEach(period -> period(monthCells(month), period));
			}
		}

		private void summary(Summary summary) {
			amount(row(), "Tổng công nợ", summary.totalDebtAmount());
			amount(row(), "Đã thanh toán", summary.paidAmount());
			amount(row(), "Còn phải trả", summary.remainingAmount());
		}

		private void deposit(Deposit deposit) {
			amount(row(), "Tổng cọc", deposit.depositAmount());
			amount(row(), "Đã dùng", deposit.usedAmount());
			amount(row(), "Còn lại", deposit.remainingAmount());
			amount(row(), "Quá", deposit.exceededAmount());
			number(row(), "Tỷ lệ đã dùng (%)", deposit.usedPercent());
			number(row(), "Số kỳ quá hạn", deposit.overduePeriodCount());
		}

		private Row monthCells(PostpaidMonthSummaryDto month) {
			Row row = row();
			row.createCell(0).setCellValue(monthLabel(month.month()));
			row.createCell(1).setCellValue(MONTH_LABELS.get(month.status()));
			return row;
		}

		/** The open period shows only its tentative total, without closing date, due date, paid or remaining amounts. */
		private void period(Row row, PostpaidPeriodSummaryDto period) {
			String range = period.startDate().format(DAY_MONTH) + " - " + period.endDate().format(DAY_MONTH);
			row.createCell(2).setCellValue(period.isTentative() ? range + TENTATIVE_SUFFIX : range);
			row.createCell(3).setCellValue(PERIOD_LABELS.get(period.status()));
			if (!period.isTentative()) {
				row.createCell(4).setCellValue(time.dateOf(period.closedAt()).format(DATE));
				row.createCell(5).setCellValue(period.dueDate().format(DATE));
			}
			row.createCell(6).setCellValue(period.purchaseOrderCount());
			money(row, 7, period.totalAmount());
			if (!period.isTentative()) {
				money(row, 8, period.paidAmount());
				money(row, 9, period.remainingAmount());
			}
		}

		private Row row() {
			return sheet.createRow(next++);
		}

		private void label(Row row, String label) {
			var cell = row.createCell(0);
			cell.setCellValue(label);
			cell.setCellStyle(bold);
		}

		private void text(Row row, String label, String value) {
			label(row, label);
			row.createCell(1).setCellValue(value);
		}

		private void amount(Row row, String label, long value) {
			label(row, label);
			money(row, 1, value);
		}

		private void number(Row row, String label, long value) {
			label(row, label);
			row.createCell(1).setCellValue(value);
		}

		private void money(Row row, int column, long value) {
			var cell = row.createCell(column);
			cell.setCellValue(value);
			cell.setCellStyle(money);
		}

		private String dateTime(Instant instant) {
			return instant.atZone(time.zone()).format(DATE_TIME);
		}
	}

	/** {@code Tháng MM/YYYY}, as written in the month column. */
	public static String monthLabel(YearMonth month) {
		return "Tháng " + month.format(MONTH);
	}
}
