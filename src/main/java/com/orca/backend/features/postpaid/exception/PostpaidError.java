package com.orca.backend.features.postpaid.exception;

import org.springframework.http.HttpStatus;

public enum PostpaidError {
	VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation.Failed", null, "Dữ liệu không hợp lệ."), FLOW_NOT_SUPPORTED(
		HttpStatus.BAD_REQUEST, "Postpaid.FlowNotSupported", "flow", "Luồng Cấp dầu mua ngoài chưa được hỗ trợ."), FLOW_INVALID(
			HttpStatus.BAD_REQUEST, "Postpaid.FlowInvalid", "flow", "Luồng thanh toán không hợp lệ."), YEAR_INVALID(HttpStatus.BAD_REQUEST,
				"Postpaid.YearInvalid", "year", "Năm không hợp lệ."), MONTH_INVALID(HttpStatus.BAD_REQUEST, "Postpaid.MonthInvalid",
					"month", "Tháng không hợp lệ."), END_DATE_REQUIRED(HttpStatus.BAD_REQUEST, "Postpaid.EndDateRequired", "endDate",
						"Vui lòng chọn ngày kết thúc."), END_DATE_BEFORE_START_DATE(HttpStatus.BAD_REQUEST,
							"Postpaid.EndDateBeforeStartDate", "endDate",
							"Ngày kết thúc không được trước ngày bắt đầu."), END_DATE_AFTER_TODAY(HttpStatus.BAD_REQUEST,
								"Postpaid.EndDateAfterToday", "endDate", "Ngày kết thúc không được sau ngày hiện tại."), NO_PURCHASE_ORDERS(
									HttpStatus.BAD_REQUEST, "Postpaid.NoPurchaseOrders", "endDate",
									"Không có đơn mua hàng nào trong kỳ chốt."), TOO_MANY_DOCUMENTS(HttpStatus.BAD_REQUEST,
										"Postpaid.TooManyDocuments", "documentIds",
										"Mỗi kỳ chốt tối đa 20 bảng kê."), PAYMENT_TYPE_REQUIRED(HttpStatus.BAD_REQUEST,
											"Postpaid.PaymentTypeRequired", "type", "Vui lòng chọn loại thanh toán."), AMOUNT_REQUIRED(
												HttpStatus.BAD_REQUEST, "Postpaid.AmountRequired", "amount",
												"Vui lòng nhập số tiền."), AMOUNT_NOT_POSITIVE(HttpStatus.BAD_REQUEST,
													"Postpaid.AmountNotPositive", "amount",
													"Số tiền thanh toán phải lớn hơn 0."), AMOUNT_INVALID(HttpStatus.BAD_REQUEST,
														"Postpaid.AmountInvalid", "amount",
														"Số tiền thanh toán không hợp lệ."), AMOUNT_EXCEEDS_REMAINING(
															HttpStatus.BAD_REQUEST, "Postpaid.AmountExceedsRemaining", "amount",
															"Số tiền không được vượt quá số tiền còn phải trả."), PAID_AT_REQUIRED(
																HttpStatus.BAD_REQUEST, "Postpaid.PaidAtRequired", "paidAt",
																"Vui lòng chọn thời gian thanh toán."), PAID_AT_IN_FUTURE(
																	HttpStatus.BAD_REQUEST, "Postpaid.PaidAtInFuture", "paidAt",
																	"Thời gian thanh toán không được sau thời điểm hiện tại."), FILE_REQUIRED(
																		HttpStatus.BAD_REQUEST, "Postpaid.FileRequired", "file",
																		"Vui lòng chọn file tải lên."), FILE_TYPE_NOT_ALLOWED(
																			HttpStatus.BAD_REQUEST, "Postpaid.FileTypeNotAllowed", "file",
																			"File upload lên không đúng định dạng."), FILE_TOO_LARGE(
																				HttpStatus.PAYLOAD_TOO_LARGE, "Postpaid.FileTooLarge",
																				"file",
																				"Dung lượng các file tải lên không quá 10MB."), DOCUMENT_EXPIRED(
																					HttpStatus.UNPROCESSABLE_CONTENT,
																					"Postpaid.DocumentExpired", "documentIds",
																					"File tải lên đã hết hạn. Vui lòng tải lại."), PERMISSION_MISSING(
																						HttpStatus.FORBIDDEN, "AuthZ.PermissionMissing",
																						null,
																						"Bạn không có quyền thực hiện thao tác này."), MODULE_DISABLED(
																							HttpStatus.NOT_FOUND, "Postpaid.ModuleDisabled",
																							null,
																							"Chức năng thanh toán trả sau đang tắt."), SUPPLIER_NOT_FOUND(
																								HttpStatus.NOT_FOUND,
																								"Postpaid.SupplierNotFound", null,
																								"Không tìm thấy nhà cung cấp."), PERIOD_NOT_FOUND(
																									HttpStatus.NOT_FOUND,
																									"Postpaid.PeriodNotFound", null,
																									"Không tìm thấy kỳ chốt công nợ."), PAYMENT_NOT_FOUND(
																										HttpStatus.NOT_FOUND,
																										"Postpaid.PaymentNotFound", null,
																										"Không tìm thấy lần thanh toán."), DOCUMENT_NOT_FOUND(
																											HttpStatus.NOT_FOUND,
																											"Postpaid.DocumentNotFound",
																											null,
																											"Không tìm thấy file."), VERSION_CONFLICT(
																												HttpStatus.CONFLICT,
																												"Postpaid.VersionConflict",
																												null,
																												"Dữ liệu đã được người khác cập nhật. Vui lòng tải lại."), NOTHING_TO_CLOSE(
																													HttpStatus.CONFLICT,
																													"Postpaid.NothingToClose",
																													null,
																													"Không có đơn mua hàng nào chưa chốt công nợ."), PERIOD_NOT_EDITABLE(
																														HttpStatus.CONFLICT,
																														"Postpaid.PeriodNotEditable",
																														null,
																														"Chỉ được chỉnh sửa kỳ chốt liền trước kỳ chưa chốt và chưa có lần thanh toán nào."), PERIOD_NOT_PAYABLE(
																															HttpStatus.CONFLICT,
																															"Postpaid.PeriodNotPayable",
																															null,
																															"Kỳ chốt công nợ đã tất toán, không thể ghi nhận thêm thanh toán."), PAYMENT_NOT_EDITABLE(
																																HttpStatus.CONFLICT,
																																"Postpaid.PaymentNotEditable",
																																null,
																																"Chỉ được chỉnh sửa lần thanh toán mới nhất."), DOCUMENT_ALREADY_ATTACHED(
																																	HttpStatus.CONFLICT,
																																	"Postpaid.DocumentAlreadyAttached",
																																	null,
																																	"File đã được gắn với kỳ chốt khác."), UNEXPECTED(
																																		HttpStatus.INTERNAL_SERVER_ERROR,
																																		"Postpaid.Unexpected",
																																		null,
																																		"Đã xảy ra lỗi. Vui lòng thử lại.");

	private final HttpStatus status;
	private final String code;
	private final String field;
	private final String message;

	PostpaidError(HttpStatus status, String code, String field, String message) {
		this.status = status;
		this.code = code;
		this.field = field;
		this.message = message;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	/** Field reported in {@code fieldErrors} by default, or {@code null} for errors without a field. */
	public String field() {
		return field;
	}

	public String message() {
		return message;
	}

	public String type() {
		return switch (status) {
			case FORBIDDEN -> "Forbidden";
			case NOT_FOUND -> "NotFound";
			case CONFLICT -> "Conflict";
			case INTERNAL_SERVER_ERROR -> "Unexpected";
			default -> "Validation";
		};
	}
}
