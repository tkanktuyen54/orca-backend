package com.orca.backend.features.postpaid.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.orca.backend.features.postpaid.dto.MutationAction;

/** Filled-in history and notification sentences (D20, D24, D25): {@code [ ]} in the templates are slots, never output. */
public final class PostpaidText {

	public static final String NOTIFICATION_MODULE = "Cây dầu";
	public static final String NOTIFICATION_FEATURE = "Thanh toán trả sau";
	private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM");

	private PostpaidText() {
	}

	/** {@code 01/04} */
	public static String dayMonth(LocalDate date) {
		return date.format(DAY_MONTH);
	}

	/** {@code 25,000,000 đ} */
	public static String money(long amount) {
		return String.format(Locale.US, "%,d đ", amount);
	}

	/** Activity {@code content}, for example {@code Đã chốt công nợ kỳ 01/04 – 10/04}. */
	public static String activity(MutationAction action, LocalDate startDate, LocalDate endDate, Integer paymentNo, Long amount) {
		return switch (action) {
			case CLOSE -> "Đã chốt công nợ kỳ " + activityRange(startDate, endDate);
			case UPDATE_CLOSING -> "Đã cập nhật kỳ chốt công nợ kỳ " + activityRange(startDate, endDate);
			case RECORD_PAYMENT ->
				"Đã ghi nhận thanh toán " + money(required(amount, "amount")) + " — Lần " + required(paymentNo, "paymentNo");
			case UPDATE_PAYMENT -> "Đã cập nhật ghi nhận thanh toán lần " + required(paymentNo, "paymentNo");
		};
	}

	/** Notification {@code content}; {@code actorName} is the actor's {@code fullName}. */
	public static String notification(MutationAction action, String supplierName, LocalDate startDate, LocalDate endDate,
		String actorName) {
		String period = dayMonth(startDate) + "-" + dayMonth(endDate);
		return "Nhà cung cấp " + supplierName + switch (action) {
			case CLOSE -> " vừa được chốt công nợ kỳ " + period + " bởi " + actorName + " và đang chờ thanh toán.";
			case UPDATE_CLOSING -> " vừa được cập nhật công nợ kỳ " + period + " bởi " + actorName + " và đang chờ thanh toán.";
			case RECORD_PAYMENT -> " vừa được ghi nhận thanh toán kỳ " + period + " bởi " + actorName + ".";
			case UPDATE_PAYMENT -> " vừa được cập nhật ghi nhận thanh toán kỳ " + period + " bởi " + actorName + ".";
		};
	}

	private static String activityRange(LocalDate startDate, LocalDate endDate) {
		return dayMonth(startDate) + " – " + dayMonth(endDate);
	}

	private static <T> T required(T value, String name) {
		if (value == null) {
			throw new IllegalArgumentException(name + " is required for a payment activity");
		}
		return value;
	}
}
