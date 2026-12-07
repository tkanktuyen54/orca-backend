package com.orca.backend.features.postpaid;

import java.time.Duration;
import java.util.List;

public final class PostpaidApiContract {

	public static final String BASE = "/api/fuel-management/v1/postpaid-payments";
	public static final String ACTOR_HEADER = "X-Postpaid-Actor";
	public static final String XLSX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
	public static final String BRANCH_CODE = "DEMO";
	public static final List<String> UPLOAD_EXTENSIONS = List.of("pdf", "jpg", "jpeg", "png", "xml");
	public static final long MAX_FILE_SIZE_BYTES = 10_485_760;
	public static final int MAX_DOCUMENTS_PER_PERIOD = 20;
	public static final Duration TEMPORARY_DOCUMENT_LIFETIME = Duration.ofHours(24);

	public static final String LOOKUPS = BASE + "/lookups";
	public static final String SUPPLIERS = BASE + "/suppliers";
	public static final String SUPPLIER = SUPPLIERS + "/{supplierId}";
	public static final String SUPPLIER_YEARS = SUPPLIER + "/years";
	public static final String SUPPLIER_OVERVIEW = SUPPLIER + "/overview";
	public static final String SUPPLIER_MONTH_PERIODS = SUPPLIER + "/months/{month}/periods";
	public static final String SUPPLIER_EXPORTS = SUPPLIER + "/exports";
	public static final String SUPPLIER_OPEN_PERIOD = SUPPLIER + "/open-period";
	public static final String SUPPLIER_CLOSINGS = SUPPLIER + "/closings";
	public static final String SUPPLIER_CLOSING_PREVIEW = SUPPLIER_CLOSINGS + "/preview";
	public static final String PERIODS = BASE + "/periods";
	public static final String PERIOD = PERIODS + "/{periodId}";
	public static final String PERIOD_ACTIVITY_HISTORY = PERIOD + "/activity-history";
	public static final String PERIOD_CLOSING = PERIOD + "/closing";
	public static final String PERIOD_CLOSING_PREVIEW = PERIOD_CLOSING + "/preview";
	public static final String PERIOD_PAYMENT_SUMMARY = PERIOD + "/payment-summary";
	public static final String PERIOD_PAYMENTS = PERIOD + "/payments";
	public static final String PERIOD_PAYMENT = PERIOD_PAYMENTS + "/{paymentId}";
	public static final String DOCUMENTS = BASE + "/documents";
	public static final String DOCUMENT = DOCUMENTS + "/{documentId}";
	public static final String DOCUMENT_CONTENT = DOCUMENT + "/content";
	public static final String NOTIFICATIONS = BASE + "/notifications";
	public static final String DEMO_RESET = BASE + "/demo/reset";

	private PostpaidApiContract() {
	}

	public static boolean covers(String path) {
		return path != null && (path.equals(BASE) || path.startsWith(BASE + "/"));
	}

	public static String documentUrl(long id) {
		return DOCUMENTS + "/" + id + "/content";
	}
}
