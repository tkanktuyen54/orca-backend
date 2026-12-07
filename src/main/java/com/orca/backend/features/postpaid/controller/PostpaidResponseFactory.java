package com.orca.backend.features.postpaid.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;

public final class PostpaidResponseFactory {

	public static final MediaType XLSX = MediaType.parseMediaType(PostpaidApiContract.XLSX_CONTENT_TYPE);
	private static final String ATTR_CHARS = "!#$&+-.^_`|~";

	private PostpaidResponseFactory() {
	}

	public static <T> PostpaidSuccessResponse<T> success(T data) {
		return new PostpaidSuccessResponse<>(true, data);
	}

	/** Export download without envelope (D11, K12). */
	public static ResponseEntity<byte[]> workbook(String fileName, byte[] contents) {
		return file(fileName, XLSX, contents);
	}

	/** Binary download with {@code Content-Disposition: attachment; filename="<ASCII>"; filename*=UTF-8''<percent-encoded>}. */
	public static ResponseEntity<byte[]> file(String fileName, MediaType contentType, byte[] contents) {
		return ResponseEntity.ok().contentType(contentType).header(HttpHeaders.CONTENT_DISPOSITION, attachment(fileName)).body(contents);
	}

	/** Non-ASCII characters, quotes and backslashes become {@code _} in {@code filename}; {@code filename*} keeps the name (RFC 6266). */
	public static String attachment(String fileName) {
		StringBuilder ascii = new StringBuilder();
		fileName.codePoints().forEach(point -> ascii.append(point >= 0x20 && point < 0x7F && point != '"' && point != '\\'
			? (char) point : '_'));
		StringBuilder encoded = new StringBuilder();
		for (byte value : fileName.getBytes(StandardCharsets.UTF_8)) {
			int unsigned = value & 0xFF;
			if (unsigned < 0x80 && (Character.isLetterOrDigit(unsigned) || ATTR_CHARS.indexOf(unsigned) >= 0)) {
				encoded.append((char) unsigned);
			} else {
				encoded.append('%').append(Character.toUpperCase(Character.forDigit(unsigned >> 4, 16)))
					.append(Character.toUpperCase(Character.forDigit(unsigned & 0xF, 16)));
			}
		}
		return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
	}
}
