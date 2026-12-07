package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.orca.backend.features.postpaid.controller.PostpaidResponseFactory;

import tools.jackson.databind.json.JsonMapper;

/**
 * Closing statements of BE-3: upload rules, download headers, delete, attach and detach through closings, 24-hour expiry (B9, C9, C10, K9,
 * K12).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidDocumentApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String DOCUMENTS = PostpaidApiContract.DOCUMENTS;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_document_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void acceptsPdfJpgJpegPngAndXmlAsTemporaryUploads() throws Exception {
		var accepted = Map.of("bang-ke.pdf", "application/pdf", "bang-ke.jpg", "image/jpeg", "bang-ke.jpeg", "image/jpeg", "bang-ke.png",
			"image/png", "bang-ke.xml", "application/xml", "BANG-KE.PDF", "application/pdf; charset=binary", "hoa-don.xml", "text/xml");
		for (var file : accepted.entrySet()) {
			String type = file.getValue().split(";")[0];
			var result = upload("closer", file.getKey(), file.getValue(), bytes(512)).andExpect(status().isOk())
				.andExpect(jsonPath("$.isSuccess").value(true)).andExpect(jsonPath("$.data.fileName").value(file.getKey()))
				.andExpect(jsonPath("$.data.contentType").value(type)).andExpect(jsonPath("$.data.size").value(512))
				.andExpect(jsonPath("$.data.uploadedAt").value("2026-04-15T03:00:00Z"))
				.andExpect(jsonPath("$.data.uploadedBy.id").value(2)).andExpect(jsonPath("$.data.uploadedBy.username").value("closer"))
				.andExpect(jsonPath("$.data.uploadedBy.fullName").value("Người chốt công nợ"));
			long id = id(result);
			result
				.andExpect(jsonPath("$.data.downloadUrl").value("/api/fuel-management/v1/postpaid-payments/documents/" + id + "/content"));
			assertThat(jdbc.queryForObject("SELECT period_id FROM postpaid_document WHERE id = ?", Long.class, id)).isNull();
		}
		upload("admin", "C:\\fakepath\\bang-ke.pdf", "application/pdf", bytes(10)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.fileName").value("bang-ke.pdf"));
	}

	@Test
	void rejectsEmptyWronglyTypedAndOversizedFilesWithoutStoringThem() throws Exception {
		long before = count();
		fieldError(upload("closer", "rong.pdf", "application/pdf", new byte[0]), 400, "Postpaid.FileRequired", "file");
		for (var file : List.of(List.of("bang-ke.txt", "text/plain"), List.of("bang-ke.exe", "application/octet-stream"),
			List.of("bang-ke.pdf", "text/html"), List.of("bang-ke.png", "application/pdf"), List.of("bang-ke", "application/pdf"),
			List.of("bang-ke.pdf", "not a type"))) {
			fieldError(upload("closer", file.get(0), file.get(1), bytes(512)), 400, "Postpaid.FileTypeNotAllowed", "file")
				.andExpect(jsonPath("$.message").value("File upload lên không đúng định dạng."))
				.andExpect(jsonPath("$.fieldErrors.file[0].metadata.maxFileSizeBytes").value(10_485_760));
		}
		fieldError(upload("closer", "qua-lon.pdf", "application/pdf", bytes(10_485_761)), 413, "Postpaid.FileTooLarge", "file")
			.andExpect(jsonPath("$.message").value("Dung lượng các file tải lên không quá 10MB."));
		fieldError(mvc.perform(multipart(DOCUMENTS).file(new MockMultipartFile("other", "a.pdf", "application/pdf", bytes(5)))), 400,
			"Validation.Failed", "file");
		for (String actor : List.of("payer", "viewer")) {
			error(upload(actor, "bang-ke.pdf", "application/pdf", bytes(5)), 403, "AuthZ.PermissionMissing");
		}
		assertThat(count()).isEqualTo(before);
		upload("closer", "vua-du.pdf", "application/pdf", bytes(10_485_760)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.size").value(10_485_760));
	}

	@Test
	void downloadsCarryTheOriginalTypeAndBothFileNames() throws Exception {
		String name = "Bảng kê tháng 4.pdf";
		byte[] contents = bytes(64);
		long id = id(upload("closer", name, "application/pdf", contents));
		mvc.perform(get(PostpaidApiContract.documentUrl(id)).header(ACTOR_HEADER, "closer")).andExpect(status().isOk())
			.andExpect(content().contentType("application/pdf")).andExpect(content().bytes(contents))
			.andExpect(header().string("Content-Disposition", PostpaidResponseFactory.attachment(name)))
			.andExpect(header().string("Content-Disposition",
				"attachment; filename=\"B_ng k_ th_ng 4.pdf\"; filename*=UTF-8''B%E1%BA%A3ng%20k%C3%AA%20th%C3%A1ng%204.pdf"));
		long attached = seededDocumentIds().getFirst();
		for (String actor : List.of("admin", "closer", "payer", "viewer")) {
			mvc.perform(get(PostpaidApiContract.documentUrl(attached)).header(ACTOR_HEADER, actor)).andExpect(status().isOk())
				.andExpect(content().contentType("application/pdf"));
		}
		error(mvc.perform(get(PostpaidApiContract.documentUrl(999_999))), 404, "Postpaid.DocumentNotFound")
			.andExpect(jsonPath("$.message").value("Không tìm thấy file."));
		error(mvc.perform(get(PostpaidApiContract.documentUrl(id)).header(ACTOR_HEADER, "ghost")), 403, "AuthZ.PermissionMissing");
	}

	@Test
	void temporaryUploadsOfAnotherActorLookMissingEverywhere() throws Exception {
		long mine = id(upload("closer", "cua-closer.pdf", "application/pdf", bytes(16)));
		for (String actor : List.of("admin", "payer", "viewer")) {
			error(download(mine, actor), 404, "Postpaid.DocumentNotFound");
		}
		error(remove(mine, "admin"), 404, "Postpaid.DocumentNotFound");
		var before = snapshot();
		fieldError(create(1, 1, day(0), List.of(mine), "admin"), 404, "Postpaid.DocumentNotFound", "documentIds")
			.andExpect(jsonPath("$.fieldErrors.documentIds[0].metadata.documentId").value(mine));
		long latest = latestPeriodId(1);
		var attached = documentIds(latest);
		var withMine = new ArrayList<>(attached);
		withMine.add(mine);
		fieldError(update(latest, 1, day(-3), withMine, "admin"), 404, "Postpaid.DocumentNotFound", "documentIds");
		assertThat(snapshot()).isEqualTo(before);
		download(mine, "closer").andExpect(status().isOk());
	}

	@Test
	void onlyTheUploaderDeletesATemporaryUploadAndAttachedOnesStay() throws Exception {
		long temporary = id(upload("closer", "tam.pdf", "application/pdf", bytes(16)));
		remove(temporary, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(temporary));
		error(download(temporary, "closer"), 404, "Postpaid.DocumentNotFound");
		error(remove(temporary, "closer"), 404, "Postpaid.DocumentNotFound");
		error(remove(999_999, "closer"), 404, "Postpaid.DocumentNotFound");

		long attached = seededDocumentIds().getFirst();
		for (String actor : List.of("closer", "admin")) {
			error(remove(attached, actor), 409, "Postpaid.DocumentAlreadyAttached");
		}
		long other = id(upload("admin", "admin.pdf", "application/pdf", bytes(16)));
		for (String actor : List.of("payer", "viewer")) {
			error(remove(other, actor), 403, "AuthZ.PermissionMissing");
		}
		download(attached, "viewer").andExpect(status().isOk());
		download(other, "admin").andExpect(status().isOk());
	}

	@Test
	void documentsAttachOnCreateAndTheUpdateListReplacesThem() throws Exception {
		long a = id(upload("closer", "a.pdf", "application/pdf", bytes(16)));
		long b = id(upload("closer", "b.png", "image/png", bytes(16)));
		var created = create(1, 1, day(0), List.of(a, b, a), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.documentCount").value(2))
			.andExpect(jsonPath("$.data.period.documents[*].id", contains((int) a, (int) b)))
			.andExpect(jsonPath("$.data.period.documents[1].contentType").value("image/png"));
		long periodId = id(created, "$.data.period.id");
		previewUpdate(periodId).andExpect(jsonPath("$.data.documents[*].id", contains((int) a, (int) b)));
		error(remove(a, "closer"), 409, "Postpaid.DocumentAlreadyAttached");
		download(a, "viewer").andExpect(status().isOk());

		long c = id(upload("closer", "c.xml", "application/xml", bytes(16)));
		update(periodId, 1, day(0), List.of(c, a), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.documentCount").value(2))
			.andExpect(jsonPath("$.data.period.documents[*].id", contains((int) a, (int) c)));
		error(download(b, "closer"), 404, "Postpaid.DocumentNotFound");
		error(download(b, "viewer"), 404, "Postpaid.DocumentNotFound");
		download(c, "viewer").andExpect(status().isOk());

		update(periodId, 2, day(0), List.of(), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.documentCount").value(0));
		assertThat(count("WHERE id IN (" + a + ", " + c + ")")).isZero();
	}

	@Test
	void attachingFailsOnAttachedOrMissingIdsAndTooManyDocumentsAndRejectedSavesKeepFiles() throws Exception {
		long latest = latestPeriodId(1);
		var attached = documentIds(latest);
		long temporary = id(upload("closer", "moi.pdf", "application/pdf", bytes(16)));
		var before = snapshot();
		fieldError(create(3, 1, day(0), attached, "closer"), 409, "Postpaid.DocumentAlreadyAttached", "documentIds")
			.andExpect(jsonPath("$.fieldErrors.documentIds[0].metadata.documentId").value(attached.getFirst().intValue()));
		fieldError(create(3, 1, day(0), List.of(temporary, 999_999L, attached.getFirst()), "closer"), 404, "Postpaid.DocumentNotFound",
			"documentIds");
		assertThat(snapshot()).isEqualTo(before);

		List<Long> many = new ArrayList<>();
		for (int index = 0; index < 21; index++) {
			many.add(id(upload("closer", "bk-" + index + ".pdf", "application/pdf", bytes(8))));
		}
		before = snapshot();
		fieldError(create(1, 1, day(0), many, "closer"), 400, "Postpaid.TooManyDocuments", "documentIds")
			.andExpect(jsonPath("$.message").value("Mỗi kỳ chốt tối đa 20 bảng kê."));
		var nineteen = new ArrayList<>(attached);
		nineteen.addAll(many.subList(0, 19));
		fieldError(update(latest, 1, day(-3), nineteen, "closer"), 400, "Postpaid.TooManyDocuments", "documentIds");
		error(update(latest, 2, day(-3), List.of(), "closer"), 409, "Postpaid.VersionConflict");
		assertThat(snapshot()).isEqualTo(before);
		update(latest, 1, day(-3), new ArrayList<>(nineteen.subList(0, 20)), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.documentCount").value(20));
	}

	@Test
	void temporaryUploadsExpireTwentyFourHoursAfterUploadByTheServerClock() throws Exception {
		long early = id(upload("closer", "som.pdf", "application/pdf", bytes(16)));
		clock.advance(Duration.ofMinutes(1));
		long late = id(upload("closer", "muon.pdf", "application/pdf", bytes(16)));
		clock.advance(Duration.ofHours(24).minusMinutes(1));
		String today = clock.today().toString();
		var before = snapshot();
		fieldError(create(1, 1, today, List.of(late, early), "closer"), 422, "Postpaid.DocumentExpired", "documentIds")
			.andExpect(jsonPath("$.errorType").value("Validation"))
			.andExpect(jsonPath("$.fieldErrors.documentIds[0].metadata.documentId").value(early));
		assertThat(snapshot()).isEqualTo(before);
		download(early, "closer").andExpect(status().isOk());

		clock.advance(Duration.ofNanos(-1000));
		create(1, 1, today, List.of(early, late), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.documentCount").value(2));
		clock.advance(Duration.ofDays(30));
		download(early, "viewer").andExpect(status().isOk());
	}

	@Test
	void expiredUploadsAreCleanedOnlyAfterASecondLifetime() throws Exception {
		long old = id(upload("closer", "cu.pdf", "application/pdf", bytes(16)));
		clock.advance(Duration.ofHours(47));
		upload("admin", "khac.pdf", "application/pdf", bytes(16)).andExpect(status().isOk());
		download(old, "closer").andExpect(status().isOk());
		fieldError(create(1, 1, clock.today().toString(), List.of(old), "closer"), 422, "Postpaid.DocumentExpired", "documentIds");
		clock.advance(Duration.ofHours(1).plusSeconds(1));
		upload("admin", "khac-2.pdf", "application/pdf", bytes(16)).andExpect(status().isOk());
		error(download(old, "closer"), 404, "Postpaid.DocumentNotFound");
		assertThat(seededDocumentIds()).hasSize(2);
	}

	private ResultActions upload(String actor, String name, String type, byte[] contents) throws Exception {
		return mvc.perform(multipart(DOCUMENTS).file(new MockMultipartFile("file", name, type, contents)).header(ACTOR_HEADER, actor));
	}

	private ResultActions download(long id, String actor) throws Exception {
		return mvc.perform(get(PostpaidApiContract.documentUrl(id)).header(ACTOR_HEADER, actor));
	}

	private ResultActions remove(long id, String actor) throws Exception {
		return mvc.perform(delete(DOCUMENTS + "/" + id).header(ACTOR_HEADER, actor));
	}

	private ResultActions create(long supplierId, int version, String endDate, List<Long> documentIds, String actor) throws Exception {
		return mvc.perform(post(PostpaidApiContract.BASE + "/suppliers/" + supplierId + "/closings").header(ACTOR_HEADER, actor)
			.contentType(MediaType.APPLICATION_JSON).content(body(version, endDate, documentIds)));
	}

	private ResultActions update(long periodId, int version, String endDate, List<Long> documentIds, String actor) throws Exception {
		return mvc.perform(put(PostpaidApiContract.BASE + "/periods/" + periodId + "/closing").header(ACTOR_HEADER, actor)
			.contentType(MediaType.APPLICATION_JSON).content(body(version, endDate, documentIds)));
	}

	private ResultActions previewUpdate(long periodId) throws Exception {
		return mvc.perform(get(PostpaidApiContract.BASE + "/periods/" + periodId + "/closing/preview").header(ACTOR_HEADER, "closer"));
	}

	private String body(int version, String endDate, List<Long> documentIds) {
		Map<String, Object> body = new HashMap<>();
		body.put("version", version);
		body.put("endDate", endDate);
		body.put("documentIds", documentIds);
		return json.writeValueAsString(body);
	}

	private static String day(int offset) {
		return T.plusDays(offset).toString();
	}

	private static byte[] bytes(int size) {
		byte[] contents = new byte[size];
		Arrays.fill(contents, (byte) ' ');
		byte[] header = "%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(header, 0, contents, 0, Math.min(header.length, size));
		return contents;
	}

	private long latestPeriodId(long supplierId) {
		return jdbc.queryForObject("SELECT id FROM postpaid_period WHERE supplier_id = ? ORDER BY start_date DESC LIMIT 1", Long.class,
			supplierId);
	}

	private List<Long> documentIds(long periodId) {
		return jdbc.queryForList("SELECT id FROM postpaid_document WHERE period_id = ? ORDER BY uploaded_at, id", Long.class, periodId);
	}

	private List<Long> seededDocumentIds() {
		return jdbc.queryForList("SELECT id FROM postpaid_document WHERE period_id IS NOT NULL ORDER BY id", Long.class);
	}

	private long count() {
		return count("");
	}

	private long count(String where) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM postpaid_document " + where, Long.class);
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return Map.of("supplier", jdbc.queryForList("SELECT id, ledger_version FROM postpaid_supplier ORDER BY id"), "period",
			jdbc.queryForList("SELECT * FROM postpaid_period ORDER BY id"), "order",
			jdbc.queryForList("SELECT id, period_id FROM postpaid_purchase_order ORDER BY id"), "document",
			jdbc.queryForList("SELECT id, owner_id, period_id, uploaded_at FROM postpaid_document ORDER BY id"), "activity",
			jdbc.queryForList("SELECT id FROM postpaid_activity ORDER BY id"), "notification",
			jdbc.queryForList("SELECT id FROM postpaid_notification ORDER BY id"));
	}

	private static long id(ResultActions result) throws Exception {
		return id(result, "$.data.id");
	}

	private static long id(ResultActions result, String path) throws Exception {
		Number value = JsonPath.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), path);
		return value.longValue();
	}

	private static ResultActions error(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code));
	}

	private static ResultActions fieldError(ResultActions result, int status, String code, String field) throws Exception {
		return error(result, status, code).andExpect(jsonPath("$.fieldErrors." + field + "[0].code").value(code));
	}
}
