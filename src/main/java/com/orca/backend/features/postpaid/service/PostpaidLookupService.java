package com.orca.backend.features.postpaid.service;

import java.text.Collator;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidActorRefDto;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidPermissionsDto;
import com.orca.backend.features.postpaid.dto.PostpaidSupplierRefDto;
import com.orca.backend.features.postpaid.repository.PostpaidPurchaseOrderRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;

/** {@code GET P/lookups}, {@code GET P/suppliers} and {@code GET P/suppliers/{supplierId}/years} (UC12.05.01 mục 3.1, D6, K10). */
@Service
public class PostpaidLookupService {

	public static final int MAX_SUPPLIERS = 50;
	private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
	private static final Pattern MARKS = Pattern.compile("\\p{M}+");

	private final PostpaidSupplierRepository suppliers;
	private final PostpaidPurchaseOrderRepository purchaseOrders;
	private final PostpaidLedgerService ledgers;
	private final PostpaidTime time;
	private final int dueSoonDays;
	private final int depositThresholdPercent;

	public PostpaidLookupService(PostpaidSupplierRepository suppliers, PostpaidPurchaseOrderRepository purchaseOrders,
		PostpaidLedgerService ledgers, PostpaidTime time, PostpaidProperties properties) {
		this.suppliers = suppliers;
		this.purchaseOrders = purchaseOrders;
		this.ledgers = ledgers;
		this.time = time;
		this.dueSoonDays = properties.dueSoonDays();
		this.depositThresholdPercent = properties.depositThresholdPercent();
	}

	/** {@code today} is the business date of the returned {@code now}, both from the BE clock. */
	public Lookups lookups(PostpaidActor actor, PostpaidFlow flow) {
		Instant now = time.now();
		return new Lookups(PostpaidApiContract.BRANCH_CODE, flow, actor.ref(), actor.permissions(), time.dateOf(now), now, dueSoonDays,
			depositThresholdPercent,
			new Upload(PostpaidApiContract.UPLOAD_EXTENSIONS, PostpaidApiContract.MAX_FILE_SIZE_BYTES));
	}

	/**
	 * Postpaid suppliers of the flow whose code or name contains the normalised {@code search}, sorted by name with the
	 * {@code vi-VN} collator at PRIMARY strength, then by code, and cut to {@value #MAX_SUPPLIERS} (K10).
	 */
	public List<PostpaidSupplierRefDto> suppliers(PostpaidFlow flow, String search) {
		String needle = normalize(search);
		Collator collator = Collator.getInstance(VIETNAMESE);
		collator.setStrength(Collator.PRIMARY);
		return suppliers.findAll(flow).stream()
			.filter(supplier -> needle.isEmpty() || normalize(supplier.code()).contains(needle)
				|| normalize(supplier.name()).contains(needle))
			.sorted(Comparator.comparing(SupplierRecord::name, collator).thenComparing(SupplierRecord::code)).limit(MAX_SUPPLIERS)
			.map(SupplierRecord::ref).toList();
	}

	/** Current year back to the year of the supplier's first purchase order, newest first; only the current year without orders. */
	public Years years(long supplierId, PostpaidFlow flow) {
		var supplier = ledgers.requireSupplier(supplierId, flow);
		int current = time.today().getYear();
		int first = purchaseOrders.earliestOrderedAt(supplier.id()).map(time::dateOf).map(LocalDate::getYear)
			.map(year -> Math.min(year, current)).orElse(current);
		return new Years(IntStream.iterate(current, year -> year >= first, year -> year - 1).boxed().toList(), current);
	}

	/** Lower case without diacritics ({@code đ}/{@code Đ} become {@code d}) and without surrounding whitespace. */
	static String normalize(String value) {
		if (value == null) {
			return "";
		}
		String decomposed = Normalizer.normalize(value.strip(), Normalizer.Form.NFD);
		return MARKS.matcher(decomposed).replaceAll("").replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT);
	}

	public record Lookups(String branchCode, PostpaidFlow flow, PostpaidActorRefDto actor, PostpaidPermissionsDto permissions,
		LocalDate today, Instant now, int dueSoonDays, int depositThresholdPercent, Upload upload) {
	}

	public record Upload(List<String> allowedExtensions, long maxFileSizeBytes) {
	}

	public record Years(List<Integer> years, int defaultYear) {
	}
}
