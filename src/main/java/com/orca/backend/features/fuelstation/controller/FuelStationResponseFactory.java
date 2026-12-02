package com.orca.backend.features.fuelstation.controller;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.orca.backend.features.fuelstation.FuelStationApiContract;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;

public final class FuelStationResponseFactory {

	public static final MediaType XLSX = MediaType.parseMediaType(FuelStationApiContract.XLSX_CONTENT_TYPE);

	private FuelStationResponseFactory() {
	}

	public static <T> FuelStationSuccessResponse<T> success(T data) {
		return new FuelStationSuccessResponse<>(true, data);
	}

	public static ResponseEntity<byte[]> workbook(String fileName, byte[] contents) {
		return ResponseEntity.ok()
			.contentType(XLSX)
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
			.body(contents);
	}

}
