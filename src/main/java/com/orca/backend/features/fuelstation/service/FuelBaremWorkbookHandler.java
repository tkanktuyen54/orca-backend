package com.orca.backend.features.fuelstation.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;

import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse.FieldError;
import com.orca.backend.features.fuelstation.exception.FuelStationException;

final class FuelBaremWorkbookHandler {

	static final String FIELD = "baremFile";
	static final int HEADER_SCAN_ROWS = 20;
	static final int MINIMUM_ROWS = 10;
	static final int MAXIMUM_ROWS = 5000;
	static final String HEIGHT_HEADER = "Chiều cao H (cm)";
	static final String VOLUME_HEADER = "Dung tích (lít)";
	private static final int MAXIMUM_REPORTED_ERRORS = 50;
	private static final String CODE = "InternalFuelStationRequest.";

	private FuelBaremWorkbookHandler() {
	}

	static FuelBaremCurveModel parse(byte[] contents) {
		try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(contents))) {
			if (workbook.getNumberOfSheets() == 0) {
				throw single(CODE + "BaremHeaderNotFound", headerMessage(), Map.of());
			}
			return parse(workbook.getSheetAt(0));
		} catch (FuelStationException error) {
			throw error;
		} catch (IOException | RuntimeException error) {
			throw single(CODE + "BaremParseFailed", "The barem file could not be read as an .xlsx workbook.", Map.of());
		}
	}

	private static FuelBaremCurveModel parse(Sheet sheet) {
		int header = findHeader(sheet);
		var issues = new ArrayList<FieldError>();
		var points = new ArrayList<FuelBaremPointDto>();
		int rowCount = 0;
		for (int index = header + 1; index <= sheet.getLastRowNum(); index++) {
			Row row = sheet.getRow(index);
			if (row == null || (blank(row.getCell(0)) && blank(row.getCell(1)))) {
				continue;
			}
			if (++rowCount > MAXIMUM_ROWS) {
				throw single(CODE + "BaremDataRowsExceeded", "The barem file exceeds " + MAXIMUM_ROWS + " data rows.",
					Map.of("maximumRowCount", MAXIMUM_ROWS));
			}
			int rowNumber = index + 1;
			BigDecimal height = number(row.getCell(0));
			BigDecimal volume = number(row.getCell(1));
			if (height == null) {
				issue(issues, CODE + "BaremHeightNotNumeric", "The height at row " + rowNumber + " is not a number.",
					Map.of("rowNumber", rowNumber));
			}
			if (volume == null) {
				issue(issues, CODE + "BaremVolumeNotNumeric", "The volume at row " + rowNumber + " is not a number.",
					Map.of("rowNumber", rowNumber));
			}
			if (height == null || volume == null) {
				continue;
			}
			BigDecimal negative = height.signum() < 0 ? height : volume.signum() < 0 ? volume : null;
			if (negative != null) {
				issue(issues, CODE + "BaremValueNegative", "The value " + negative.toPlainString() + " at row " + rowNumber
					+ " is negative.", Map.of("rowNumber", rowNumber, "value", negative));
				continue;
			}
			FuelBaremPointDto previous = points.isEmpty() ? null : points.getLast();
			if (previous != null && height.compareTo(previous.heightCm()) <= 0) {
				issue(issues, CODE + "BaremHeightNotIncreasing", "The heights between " + previous.heightCm().toPlainString()
					+ " and " + height.toPlainString() + " are not increasing.",
					Map.of("rowNumber", rowNumber,
						"previousHeightCm", previous.heightCm(), "heightCm", height));
				continue;
			}
			if (previous != null && volume.compareTo(previous.volumeLiters()) < 0) {
				issue(issues, CODE + "BaremVolumeDecreasing", "The volume at row " + rowNumber + " is lower than the previous row.",
					Map.of("rowNumber", rowNumber, "previousVolumeLiters", previous.volumeLiters(), "volumeLiters", volume));
				continue;
			}
			points.add(new FuelBaremPointDto(points.size() + 1, height, volume));
		}
		if (rowCount < MINIMUM_ROWS) {
			throw single(CODE + "BaremDataRowsInsufficient", "The barem file needs at least " + MINIMUM_ROWS
				+ " data rows.", Map.of("rowCount", rowCount, "minimumRowCount", MINIMUM_ROWS));
		}
		if (!issues.isEmpty()) {
			throw failure(issues);
		}
		return new FuelBaremCurveModel(points);
	}

	static byte[] template() {
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			Sheet sheet = workbook.createSheet("Barem");
			var font = workbook.createFont();
			font.setBold(true);
			var bold = workbook.createCellStyle();
			bold.setFont(font);
			Row header = sheet.createRow(0);
			header.createCell(0).setCellValue(HEIGHT_HEADER);
			header.createCell(1).setCellValue(VOLUME_HEADER);
			header.getCell(0).setCellStyle(bold);
			header.getCell(1).setCellStyle(bold);
			for (int height = 0; height <= 100; height++) {
				Row row = sheet.createRow(height + 1);
				row.createCell(0).setCellValue(height);
				row.createCell(1).setCellValue(height * 50);
			}
			sheet.setColumnWidth(0, 22 * 256);
			sheet.setColumnWidth(1, 22 * 256);
			sheet.createFreezePane(0, 1);
			workbook.write(output);
			return output.toByteArray();
		} catch (IOException error) {
			throw new IllegalStateException("Unable to write the barem template", error);
		}
	}

	private static int findHeader(Sheet sheet) {
		int last = Math.min(sheet.getLastRowNum(), HEADER_SCAN_ROWS - 1);
		for (int index = 0; index <= last; index++) {
			Row row = sheet.getRow(index);
			if (row != null && headerMatches(row.getCell(0), "chiều cao h") && headerMatches(row.getCell(1), "dung tích")) {
				return index;
			}
		}
		throw single(CODE + "BaremHeaderNotFound", headerMessage(), Map.of());
	}

	private static boolean headerMatches(Cell cell, String expected) {
		if (cell == null || cell.getCellType() != CellType.STRING) {
			return false;
		}
		String text = Normalizer.normalize(cell.getStringCellValue(), Normalizer.Form.NFC).replaceAll("[\\r\\n]+", " ")
			.replaceAll("\\s+", " ").strip();
		return text.toLowerCase(Locale.ROOT).contains(expected);
	}

	private static boolean blank(Cell cell) {
		if (cell == null) {
			return true;
		}
		return switch (cell.getCellType()) {
			case BLANK -> true;
			case STRING -> cell.getStringCellValue().isBlank();
			default -> false;
		};
	}

	private static BigDecimal number(Cell cell) {
		if (cell == null) {
			return null;
		}
		CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
		return switch (type) {
			case NUMERIC -> {
				double value = cell.getNumericCellValue();
				yield Double.isFinite(value) ? FuelBaremCurveModel.scale(BigDecimal.valueOf(value)) : null;
			}
			case STRING -> parseText(cell.getStringCellValue());
			default -> null;
		};
	}

	private static BigDecimal parseText(String value) {
		String text = value.strip().replace(" ", "");
		if (text.indexOf('.') < 0) {
			text = text.replace(',', '.');
		}
		if (!text.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)")) {
			return null;
		}
		return FuelBaremCurveModel.scale(new BigDecimal(text));
	}

	private static void issue(List<FieldError> issues, String code, String message, Map<String, ?> metadata) {
		if (issues.size() < MAXIMUM_REPORTED_ERRORS) {
			issues.add(new FieldError(code, message, metadata));
		}
	}

	private static String headerMessage() {
		return "No valid header was found. The sheet needs '" + HEIGHT_HEADER + "' and '" + VOLUME_HEADER + "' columns.";
	}

	private static FuelStationException single(String code, String message, Map<String, ?> metadata) {
		return FuelStationException.validation(FIELD, code, message, metadata);
	}

	static FuelStationException failure(List<FieldError> issues) {
		boolean sameCode = issues.stream().map(FieldError::code).distinct().count() == 1;
		String code = sameCode ? issues.getFirst().code() : "Validation.Failed";
		String message = sameCode ? issues.getFirst().message() : "The barem file has invalid rows.";
		Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		fields.put(FIELD, List.copyOf(issues));
		return new FuelStationException(HttpStatus.BAD_REQUEST, code, "Validation", message, fields);
	}
}
