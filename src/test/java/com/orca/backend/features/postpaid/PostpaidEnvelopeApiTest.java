package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import com.orca.backend.features.postpaid.controller.PostpaidEndpoint;
import com.orca.backend.features.postpaid.controller.PostpaidResponseFactory;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.service.PostpaidActor;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;

/**
 * Shared envelope, actor and flow handling through a probe controller under {@code P}, as BE-1…BE-4 controllers will use them:
 * A12, E2, E3, E4 and the error table of the contract.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidEnvelopeApiTest.Probes.class)
class PostpaidEnvelopeApiTest {

	private static final String PROBE = PostpaidApiContract.BASE + "/test-probe";

	@Autowired
	private MockMvc mvc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_envelope_test");
	}

	@Test
	void missingHeaderIsAdminAndEveryDemoActorCanView() throws Exception {
		mvc.perform(get(PROBE + "/view")).andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.actor.id").value(1)).andExpect(jsonPath("$.data.actor.username").value("admin"))
			.andExpect(jsonPath("$.data.actor.fullName").value("Quản trị viên"))
			.andExpect(jsonPath("$.data.permissions.view").value(true)).andExpect(jsonPath("$.data.permissions.close").value(true))
			.andExpect(jsonPath("$.data.permissions.pay").value(true)).andExpect(jsonPath("$.data.flow").value("purchase"));
		for (var actor : PostpaidActorResolver.all()) {
			mvc.perform(get(PROBE + "/view").header(ACTOR_HEADER, actor.username())).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.actor.id").value(actor.id()))
				.andExpect(jsonPath("$.data.actor.fullName").value(actor.fullName()))
				.andExpect(jsonPath("$.data.permissions.close").value(actor.canClose()))
				.andExpect(jsonPath("$.data.permissions.pay").value(actor.canPay()));
		}
	}

	@Test
	void unknownActorIsForbidden() throws Exception {
		forbidden(mvc.perform(get(PROBE + "/view").header(ACTOR_HEADER, "ghost")));
		forbidden(mvc.perform(get(PROBE + "/view").header(ACTOR_HEADER, "ADMIN")));
	}

	@Test
	void closeAndPayRoutesCheckTheirPermission() throws Exception {
		for (String actor : List.of("admin", "closer")) {
			mvc.perform(get(PROBE + "/close").header(ACTOR_HEADER, actor)).andExpect(status().isOk());
		}
		for (String actor : List.of("payer", "viewer")) {
			forbidden(mvc.perform(get(PROBE + "/close").header(ACTOR_HEADER, actor)));
		}
		for (String actor : List.of("admin", "payer")) {
			mvc.perform(get(PROBE + "/pay").header(ACTOR_HEADER, actor)).andExpect(status().isOk());
		}
		for (String actor : List.of("closer", "viewer")) {
			forbidden(mvc.perform(get(PROBE + "/pay").header(ACTOR_HEADER, actor)));
		}
	}

	@Test
	void flowDefaultsToPurchaseAndRejectsOtherValues() throws Exception {
		mvc.perform(get(PROBE + "/view").param("flow", "purchase")).andExpect(jsonPath("$.data.flow").value("purchase"));
		mvc.perform(get(PROBE + "/view").param("flow", "")).andExpect(jsonPath("$.data.flow").value("purchase"));
		fieldError(mvc.perform(get(PROBE + "/view").param("flow", "external-supply")), 400, "Postpaid.FlowNotSupported", "flow")
			.andExpect(jsonPath("$.message").value("Luồng Cấp dầu mua ngoài chưa được hỗ trợ."));
		fieldError(mvc.perform(get(PROBE + "/view").param("flow", "fuel")), 400, "Postpaid.FlowInvalid", "flow");
		fieldError(mvc.perform(get(PROBE + "/view").param("flow", "Purchase")), 400, "Postpaid.FlowInvalid", "flow");
		forbidden(mvc.perform(get(PROBE + "/view").param("flow", "external-supply").header(ACTOR_HEADER, "ghost")));
	}

	@Test
	void bindingProblemsAreValidationFailed() throws Exception {
		fieldError(mvc.perform(get(PROBE + "/number").param("value", "abc")), 400, "Validation.Failed", "value");
		fieldError(mvc.perform(get(PROBE + "/number")), 400, "Validation.Failed", "value");
		mvc.perform(post(PROBE + "/body").contentType(MediaType.APPLICATION_JSON).content("{")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed")).andExpect(jsonPath("$.errorType").value("Validation"))
			.andExpect(jsonPath("$.fieldErrors").value(anEmptyMap()));
		fieldError(mvc.perform(post(PROBE + "/body").contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "Validation.Failed",
			"version");
		mvc.perform(post(PROBE + "/body").contentType(MediaType.APPLICATION_JSON).content("{\"version\":2}")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data").value(2));
		fieldError(mvc.perform(post(PROBE + "/body").contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"abc\"}")), 400,
			"Validation.Failed", "version");
	}

	@Test
	void paidAtNeedsAnOffsetAndIsReportedOnItsField() throws Exception {
		for (String paidAt : List.of("2026-04-11T09:15:00Z", "2026-04-11T09:15:00+00:00", "2026-04-11T16:15:00+07:00")) {
			mvc.perform(post(PROBE + "/paid-at").contentType(MediaType.APPLICATION_JSON).content("{\"paidAt\":\"" + paidAt + "\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data").value("2026-04-11T09:15:00Z"));
		}
		for (String paidAt : List.of("2026-04-11T09:15:00", "11/04/2026 09:15", "2026-04-11")) {
			fieldError(mvc.perform(post(PROBE + "/paid-at").contentType(MediaType.APPLICATION_JSON)
				.content("{\"paidAt\":\"" + paidAt + "\"}")), 400, "Validation.Failed", "paidAt")
				.andExpect(jsonPath("$.errorType").value("Validation"));
		}
	}

	@Test
	void severalFieldErrorsOfOneStepBecomeValidationFailed() throws Exception {
		mvc.perform(get(PROBE + "/fields")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors.endDate[0].code").value("Postpaid.EndDateBeforeStartDate"))
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.startDate").value("2026-04-11"))
			.andExpect(jsonPath("$.fieldErrors.amount[0].code").value("Postpaid.AmountRequired"));
		fieldError(mvc.perform(get(PROBE + "/fields").param("single", "true")), 400, "Postpaid.EndDateBeforeStartDate", "endDate")
			.andExpect(jsonPath("$.message").value("Ngày kết thúc không được trước ngày bắt đầu."))
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.startDate").value("2026-04-11"));
	}

	@Test
	void conflictAndNotFoundUseTheirTypes() throws Exception {
		mvc.perform(get(PROBE + "/error").param("code", "VERSION_CONFLICT")).andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("Postpaid.VersionConflict")).andExpect(jsonPath("$.errorType").value("Conflict"))
			.andExpect(jsonPath("$.fieldErrors").value(anEmptyMap()));
		mvc.perform(get(PROBE + "/error").param("code", "PERIOD_NOT_FOUND")).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.errorType").value("NotFound"));
		fieldError(mvc.perform(get(PROBE + "/error").param("code", "DOCUMENT_EXPIRED")), 422, "Postpaid.DocumentExpired", "documentIds");
	}

	@Test
	void unexpectedErrorsAreAToastSafe500() throws Exception {
		mvc.perform(get(PROBE + "/boom")).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(500)).andExpect(jsonPath("$.errorCode").value("Postpaid.Unexpected"))
			.andExpect(jsonPath("$.errorType").value("Unexpected"))
			.andExpect(jsonPath("$.message").value("Đã xảy ra lỗi. Vui lòng thử lại."));
	}

	@Test
	void oversizedUploadsAreFileTooLarge() throws Exception {
		fieldError(mvc.perform(get(PROBE + "/too-large")), 413, "Postpaid.FileTooLarge", "file")
			.andExpect(jsonPath("$.fieldErrors.file[0].metadata.maxFileSizeBytes").value(10_485_760))
			.andExpect(jsonPath("$.fieldErrors.file[0].metadata.allowedExtensions[4]").value("xml"));
		fieldError(mvc.perform(get(PostpaidApiContract.BASE + "/test-unscoped/too-large")), 413, "Postpaid.FileTooLarge", "file");
	}

	@Test
	void downloadsCarryAsciiAndUtf8FileNames() throws Exception {
		mvc.perform(get(PROBE + "/download")).andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
			.andExpect(header().string("Content-Disposition",
				"attachment; filename=\"B_ng k_ _Th_ng 4_.pdf\"; filename*=UTF-8''B%E1%BA%A3ng%20k%C3%AA%20%22Th%C3%A1ng%204%22.pdf"));
		mvc.perform(get(PROBE + "/workbook")).andExpect(status().isOk())
			.andExpect(content().contentType(PostpaidApiContract.XLSX_CONTENT_TYPE)).andExpect(header().string("Content-Disposition",
				"attachment; filename=\"cong-no-tra-sau-NCC-TS-01-2026.xlsx\"; filename*=UTF-8''cong-no-tra-sau-NCC-TS-01-2026.xlsx"));
	}

	private static ResultActions forbidden(ResultActions result) throws Exception {
		return result.andExpect(status().isForbidden()).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(403)).andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"))
			.andExpect(jsonPath("$.errorType").value("Forbidden"))
			.andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác này."));
	}

	private static ResultActions fieldError(ResultActions result, int status, String code, String field) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code))
			.andExpect(jsonPath("$.fieldErrors." + field + "[0].code").value(code));
	}

	@TestConfiguration(proxyBeanMethods = false)
	@Import({ProbeController.class, UnscopedProbeController.class})
	static class Probes {
	}

	@PostpaidEndpoint
	static class ProbeController {

		private final PostpaidActorResolver actors;

		ProbeController(PostpaidActorResolver actors) {
			this.actors = actors;
		}

		@GetMapping(PROBE + "/view")
		PostpaidSuccessResponse<Map<String, Object>> view(@RequestHeader(name = ACTOR_HEADER, required = false) String header,
			@RequestParam(required = false) String flow) {
			PostpaidActor actor = actors.resolve(header).requireView();
			return PostpaidResponseFactory.success(Map.of("actor", actor.ref(), "permissions", actor.permissions(), "flow",
				PostpaidFlow.parse(flow)));
		}

		@GetMapping(PROBE + "/close")
		PostpaidSuccessResponse<Long> close(@RequestHeader(name = ACTOR_HEADER, required = false) String header) {
			return PostpaidResponseFactory.success(actors.resolve(header).requireClose().id());
		}

		@GetMapping(PROBE + "/pay")
		PostpaidSuccessResponse<Long> pay(@RequestHeader(name = ACTOR_HEADER, required = false) String header) {
			return PostpaidResponseFactory.success(actors.resolve(header).requirePay().id());
		}

		@GetMapping(PROBE + "/number")
		PostpaidSuccessResponse<Long> number(@RequestParam long value) {
			return PostpaidResponseFactory.success(value);
		}

		@PostMapping(PROBE + "/body")
		PostpaidSuccessResponse<Integer> body(@Valid @RequestBody VersionBody body) {
			return PostpaidResponseFactory.success(body.version());
		}

		@PostMapping(PROBE + "/paid-at")
		PostpaidSuccessResponse<Instant> paidAt(@RequestBody PaidAtBody body) {
			return PostpaidResponseFactory.success(body.paidAt().toInstant());
		}

		@GetMapping(PROBE + "/fields")
		PostpaidSuccessResponse<Void> fields(@RequestParam(defaultValue = "false") boolean single) {
			var endDate = PostpaidException.of(PostpaidError.END_DATE_BEFORE_START_DATE, Map.of("startDate", "2026-04-11"));
			throw single ? PostpaidException.fields(List.of(endDate))
				: PostpaidException.fields(List.of(endDate, PostpaidException.of(PostpaidError.AMOUNT_REQUIRED)));
		}

		@GetMapping(PROBE + "/error")
		PostpaidSuccessResponse<Void> error(@RequestParam String code) {
			throw PostpaidException.of(PostpaidError.valueOf(code));
		}

		@GetMapping(PROBE + "/boom")
		PostpaidSuccessResponse<Void> boom() {
			throw new IllegalStateException("probe failure");
		}

		@GetMapping(PROBE + "/too-large")
		PostpaidSuccessResponse<Void> tooLarge() {
			throw new MaxUploadSizeExceededException(PostpaidApiContract.MAX_FILE_SIZE_BYTES);
		}

		@GetMapping(PROBE + "/download")
		ResponseEntity<byte[]> download() {
			return PostpaidResponseFactory.file("Bảng kê \"Tháng 4\".pdf", MediaType.APPLICATION_PDF,
				"%PDF-1.4".getBytes(StandardCharsets.US_ASCII));
		}

		@GetMapping(PROBE + "/workbook")
		ResponseEntity<byte[]> workbook() {
			return PostpaidResponseFactory.workbook("cong-no-tra-sau-NCC-TS-01-2026.xlsx", new byte[] {1});
		}
	}

	/** Not a postpaid endpoint: the multipart limit error reaches Spring's default resolver, as it does before handler lookup. */
	@RestController
	static class UnscopedProbeController {

		@GetMapping(PostpaidApiContract.BASE + "/test-unscoped/too-large")
		void tooLarge() {
			throw new MaxUploadSizeExceededException(PostpaidApiContract.MAX_FILE_SIZE_BYTES);
		}
	}

	record VersionBody(@NotNull Integer version) {
	}

	record PaidAtBody(OffsetDateTime paidAt) {
	}
}
