package com.orca.backend.features.fuelstation.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Consumer;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.orca.backend.features.fuelstation.dto.response.FuelStationListItemResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestListItemResponse;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;

final class FuelListWorkbookExporter {

	private FuelListWorkbookExporter() {
	}

	static byte[] stations(List<FuelStationListItemResponse> stations) {
		return workbook("Cây dầu nội bộ", new String[] {"Mã cây dầu", "Tên cây dầu", "Trạng thái", "Địa chỉ",
			"Mã người đại diện", "Người đại diện", "Tồn hiện tại (L)", "Dung tích tối đa (L)",
			"Ngưỡng bơm tối thiểu (L)", "Ngưỡng kích hoạt PO (L)", "Ngày tạo (UTC)"},
			sheet -> stations.forEach(row -> sheet.append(row.code(), row.name(), label(row.status()), row.address(),
				row.representativeCode(), row.representativeName(), row.currentFuelLiters(), row.totalCapacityLiters(),
				row.minimumPumpThresholdLiters(), row.poTriggerLiters(), row.createdAtUtc())));
	}

	static byte[] requests(List<FuelStationRequestListItemResponse> requests) {
		return workbook("Yêu cầu cây dầu", new String[] {"Mã yêu cầu", "Tên cây dầu", "Trạng thái", "Người tạo",
			"Ngày tạo (UTC)", "Ngày cập nhật (UTC)"},
			sheet -> requests.forEach(row -> sheet.append(row.code(), row.name(), label(row.status()),
				row.createdByDisplayName(), row.createdAtUtc(), row.updatedAtUtc())));
	}

	private static byte[] workbook(String name, String[] headers, Consumer<Rows> populate) {
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			Sheet sheet = workbook.createSheet(name);
			var dateStyle = workbook.createCellStyle();
			dateStyle.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy hh:mm:ss"));
			var headerFont = workbook.createFont();
			headerFont.setBold(true);
			var headerStyle = workbook.createCellStyle();
			headerStyle.setFont(headerFont);
			var header = sheet.createRow(0);
			for (int index = 0; index < headers.length; index++) {
				var cell = header.createCell(index);
				cell.setCellValue(headers[index]);
				cell.setCellStyle(headerStyle);
				sheet.setColumnWidth(index, 28 * 256);
			}
			sheet.createFreezePane(0, 1);
			populate.accept(new Rows(sheet, dateStyle));
			workbook.write(output);
			return output.toByteArray();
		} catch (IOException error) {
			throw new IllegalStateException("Unable to write the fuel station export", error);
		}
	}

	private static String label(String status) {
		return switch (status) {
			case FuelStationRepository.ACTIVE -> "Đang hoạt động";
			case FuelStationRepository.INACTIVE -> "Chưa hoạt động";
			case FuelRequestPolicy.DRAFT -> "Bản nháp";
			case FuelRequestPolicy.PENDING_APPROVAL -> "Chờ duyệt";
			case FuelRequestPolicy.CONFIRMED -> "Đã duyệt";
			case FuelRequestPolicy.REJECTED -> "Từ chối";
			case FuelRequestPolicy.REVOKED -> "Đã thu hồi";
			default -> status;
		};
	}

	private record Rows(Sheet sheet, CellStyle dateStyle) {
		private void append(Object... values) {
			var row = sheet.createRow(sheet.getLastRowNum() + 1);
			for (int index = 0; index < values.length; index++) {
				var cell = row.createCell(index);
				switch (values[index]) {
					case String text -> cell.setCellValue(text);
					case Number number -> cell.setCellValue(number.doubleValue());
					case Instant instant -> {
						cell.setCellValue(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
						cell.setCellStyle(dateStyle);
					}
					case null -> cell.setBlank();
					default -> throw new IllegalArgumentException("Unsupported export cell value");
				}
			}
		}
	}
}
