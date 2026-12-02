package com.orca.backend.features.fuelstation;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.CREATION_REQUESTS;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.XLSX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;

import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.NewDocument;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository.StationSnapshot;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FuelCreateApiTest {

	private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

	@Autowired
	private MockMvc mvc;
	@Autowired
	private FuelStationRequestRepository requests;
	@Autowired
	private FuelStationRepository stations;
	@Autowired
	private FuelDocumentRepository documents;
	@Autowired
	private JdbcTemplate jdbc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String mysqlUrl = System.getenv("ORCA_FUEL_TEST_MYSQL_URL");
		registry.add("spring.datasource.url", () -> mysqlUrl == null
			? "jdbc:h2:mem:orca_fuel_create_test;MODE=MySQL" : mysqlUrl);
		registry.add("spring.datasource.username", () -> mysqlUrl == null ? "sa" : "root");
		registry.add("spring.datasource.password", () -> "");
	}

	@Test
	void baremUploadParsesTemplateAndReportsWorksheetRows() throws Exception {
		byte[] template = mvc.perform(get(STATIONS + "/barem/template"))
			.andExpect(status().isOk()).andExpect(content().contentType(XLSX))
			.andReturn().getResponse().getContentAsByteArray();
		try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(template))) {
			assertThat(workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("Chiều cao H (cm)");
		}
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("template.xlsx", template)).header(ACTOR_HEADER, "creator")
			.param("sensorVendor", "igas").param("externalSensorKey", "IGAS-DEMO-001"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.conversionMethod").value("piecewiseLinearInterpolation"))
			.andExpect(jsonPath("$.data.pointCount").value(101))
			.andExpect(jsonPath("$.data.maxVolumeLiters").value(5000))
			.andExpect(jsonPath("$.data.points[1].sortOrder").value(2))
			.andExpect(jsonPath("$.data.currentVolume.currentHeightCm").value(40))
			.andExpect(jsonPath("$.data.currentVolume.currentVolumeLiters").value(2000))
			.andExpect(jsonPath("$.data.fileDocumentId").isNumber())
			.andExpect(jsonPath("$.data.sourceContentHash").isString());

		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", workbook(rows -> {
			rows.add("Chiều cao H\n(cm)", "Dung tích (lít)");
			for (int height = 0; height < 12; height++) {
				rows.add(height, height == 5 ? -120 : height * 10);
			}
		}))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremValueNegative"))
			.andExpect(jsonPath("$.fieldErrors.baremFile[0].metadata.rowNumber").value(7))
			.andExpect(jsonPath("$.fieldErrors.baremFile[0].metadata.value").value(-120));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", workbook(rows -> {
			rows.add("Chiều cao H", "Dung tích");
			for (int height = 0; height < 12; height++) {
				rows.add(height == 4 ? 2 : height, height == 8 ? "abc" : String.valueOf(height * 10));
			}
		}))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors.baremFile[0].code").value("InternalFuelStationRequest.BaremHeightNotIncreasing"))
			.andExpect(jsonPath("$.fieldErrors.baremFile[0].metadata.rowNumber").value(6))
			.andExpect(jsonPath("$.fieldErrors.baremFile[1].code").value("InternalFuelStationRequest.BaremVolumeNotNumeric"))
			.andExpect(jsonPath("$.fieldErrors.baremFile[1].metadata.rowNumber").value(10));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", workbook(rows -> {
			rows.add("Chiều cao H", "Dung tích");
			rows.add(0, 0);
		}))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremDataRowsInsufficient"))
			.andExpect(jsonPath("$.fieldErrors.baremFile[0].metadata.minimumRowCount").value(10));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", workbook(rows -> rows.add("H", "V")))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremHeaderNotFound"));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", "not a workbook".getBytes())))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremParseFailed"));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xls", template)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremUploadFileTypeUnsupported"));
		mvc.perform(multipart(STATIONS + "/barem/upload"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.BaremUploadFileRequired"));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", template))
			.param("sensorVendor", "igas").param("externalSensorKey", "IGAS-DEMO-OFFLINE"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.SensorNotOnline"));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", template)).param("externalSensorKey", "NOPE")
			.param("sensorVendor", "igas"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("IgasSensor.NotFound"));
		mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("b.xlsx", template)).header(ACTOR_HEADER, "viewer"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
	}

	@Test
	void baremPreviewEnforcesOwnershipExpiryAndSensorRange() throws Exception {
		long barem = uploadBarem("creator", 100);
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", """
			{"fileAttachmentId":%d,"sensor":{"vendor":"igas","externalSensorKey":"IGAS-DEMO-002"}}
			""".formatted(barem)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.fileAttachmentId").value((int) barem))
			.andExpect(jsonPath("$.data.currentVolume.currentVolumeLiters").value(3250))
			.andExpect(jsonPath("$.data", not(hasKey("isValid"))));
		long shortBarem = uploadBarem("creator", 50);
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", """
			{"fileAttachmentId":%d,"sensor":{"vendor":"igas","externalSensorKey":"IGAS-DEMO-002"}}
			""".formatted(shortBarem)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("FuelTankBarem.HeightAboveRange"));
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", """
			{"fileAttachmentId":%d,"sensor":{"vendor":"igas","externalSensorKey":"IGAS-DEMO-NO-READING"}}
			""".formatted(barem)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.SensorReadingRequired"));
		mvc.perform(json(post(STATIONS + "/barem/preview"), "admin", "{\"fileAttachmentId\":" + barem + "}"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("Document.AccessDenied"));
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", "{}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Document.FileDocumentIdInvalid"));
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", "{\"fileAttachmentId\":999999}"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("Document.NotFound"));
		long expired = documents.insert(new NewDocument("creator", FuelDocumentRepository.BAREM, "old.xlsx", XLSX.toString(),
			new byte[] {1}, "hash", "[{\"sortOrder\":1,\"heightCm\":0,\"volumeLiters\":0}]",
			Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z")));
		mvc.perform(json(post(STATIONS + "/barem/preview"), "creator", "{\"fileAttachmentId\":" + expired + "}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.errorCode").value("Document.TemporaryFileExpired"));
	}

	@Test
	void sensorCheckReportsConnectionOutcomesWithoutFailing() throws Exception {
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), "viewer", """
			{"vendor":"igas","externalSensorKey":"IGAS-DEMO-002"}
			"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.sensorExternalId").value("IGAS-DEMO-002"))
			.andExpect(jsonPath("$.data.name").value("Cảm biến iGAS 02"))
			.andExpect(jsonPath("$.data.isConnected").value(true))
			.andExpect(jsonPath("$.data.status").value("connected"))
			.andExpect(jsonPath("$.data.lastHeightCm").value(65))
			.andExpect(jsonPath("$.data.lastVolumeLiters").value(nullValue()))
			.andExpect(jsonPath("$.data.messageCode").value("volumeSensorUnlinked"))
			.andExpect(jsonPath("$.data.responseTimeMs").isNumber())
			.andExpect(jsonPath("$.data.isLinked").value(false));
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, """
			{"vendor":"igas","sensorExternalId":"IGAS-DEMO-OFFLINE"}
			"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("disconnected"))
			.andExpect(jsonPath("$.data.messageCode").value("sensorNotReachable"))
			.andExpect(jsonPath("$.data.lastReadingAtUtc").value(nullValue()));
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, """
			{"vendor":"igas","sensorExternalId":"IGAS-DEMO-NO-READING"}
			"""))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.messageCode").value("sensorReadingMissing"));

		long barem = uploadBarem("admin", 100);
		long source = requests.insert("admin", new RequestState("confirmed", 2, "Đã duyệt", "{}", null, barem, null, null,
			null, null), Instant.parse("2026-04-10T00:00:00Z"));
		stations.insert(new StationSnapshot(source, stations.nextCode(), "inactive", "Đã duyệt", "Hà Nội", 1, null,
			"IGAS-DEMO-001", new BigDecimal("5000"), new BigDecimal("2000"), new BigDecimal("250"), new BigDecimal("800"), "{}"),
			Instant.parse("2026-04-10T00:00:00Z"));
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, """
			{"vendor":"igas","sensorExternalId":"IGAS-DEMO-001"}
			"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.messageCode").value("sensorReachable"))
			.andExpect(jsonPath("$.data.lastVolumeLiters").value(2000))
			.andExpect(jsonPath("$.data.isLinked").value(true));

		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, "{\"vendor\":\"igas\",\"sensorExternalId\":\"X\"}"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("IgasSensor.NotFound"));
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, "{\"vendor\":\"other\",\"sensorExternalId\":\"X\"}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("IgasSensor.VendorInvalid"));
		mvc.perform(json(post(STATIONS + "/sensors/igas/check"), null, "{\"vendor\":\"igas\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.sensorExternalId[0].code").value("IgasSensor.SensorExternalIdRequired"));
	}

	@Test
	void draftLifecycleKeepsVersionsOwnershipAndHistory() throws Exception {
		String created = mvc.perform(json(post(CREATION_REQUESTS), "creator", "{\"changes\":{\"name\":\"  Nháp Hà Đông \"}}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.version").value(1))
			.andExpect(jsonPath("$.data.draftRevisionId").value(1))
			.andExpect(jsonPath("$.data.revision").value(nullValue()))
			.andExpect(jsonPath("$.data.workflow.state").value("draft"))
			.andExpect(jsonPath("$.data.workflow.availableActions", contains("update", "submit", "delete")))
			.andReturn().getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(created, "$.data.id")).longValue();
		assertThat(requests.findById(id).orElseThrow().state().name()).isEqualTo("Nháp Hà Đông");

		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "approver", "{\"version\":1,\"changes\":{}}"))
			.andExpect(status().isForbidden());
		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "admin", "{\"version\":1,\"changes\":{}}"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.NotFound"));
		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "creator",
			"{\"version\":2,\"draftRevisionId\":2,\"changes\":{}}"))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.VersionConflict"));
		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "creator",
			"{\"version\":1,\"draftRevisionId\":1,\"changes\":{\"name\":\"" + "x".repeat(41) + "\"}}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.name[0].code").value("InternalFuelStationRequest.NameTooLong"));
		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "creator",
			"{\"version\":1,\"draftRevisionId\":1,\"changes\":{\"name\":\"Cây dầu Hà Đông\",\"tanks\":[{\"capacityLiters\":5000}]}}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2));
		assertThat(requests.findById(id).orElseThrow().state().proposalJson()).contains("\"name\":\"Bể 1\"");

		mvc.perform(json(post(CREATION_REQUESTS + "/" + id + "/submit"), "creator", "{\"version\":2,\"draftRevisionId\":2}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors['location.address.fullAddress'][0].code")
				.value("InternalFuelStationRequest.AddressRequired"))
			.andExpect(jsonPath("$.fieldErrors['tanks[0].sensor.externalSensorKey'][0].code")
				.value("IgasSensor.SensorExternalIdRequired"))
			.andExpect(jsonPath("$.fieldErrors['tanks[0].baremFileId'][0].code")
				.value("InternalFuelStationRequest.BaremUploadFileRequired"));

		long barem = uploadBarem("creator", 100);
		long image = uploadImage("creator");
		mvc.perform(json(post(CREATION_REQUESTS + "/" + id + "/submit"), "creator",
			"{\"version\":2,\"draftRevisionId\":2,\"changes\":" + proposal(barem, image, "IGAS-DEMO-001", "\"liters\":250", 5000) + "}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.version").value(3))
			.andExpect(jsonPath("$.data.draftRevisionId").value(nullValue()))
			.andExpect(jsonPath("$.data.revision.no").value(1))
			.andExpect(jsonPath("$.data.revision.revisionHash").isString())
			.andExpect(jsonPath("$.data.workflow.state").value("pendingApproval"))
			.andExpect(jsonPath("$.data.workflow.availableActions", contains("revoke")));
		var stored = requests.findById(id).orElseThrow().state();
		assertThat(stored.imageFileId()).isEqualTo(image);
		assertThat(stored.baremFileId()).isEqualTo(barem);
		assertThat(stored.latestRevisionId()).isNotNull();
		assertThat(requests.findActivities(id)).extracting(activity -> activity.action())
			.containsExactly("submit", "update", "create");

		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "creator", "{\"version\":3,\"changes\":{}}"))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.InvalidTransition"));
		mvc.perform(delete(CREATION_REQUESTS + "/" + id).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isConflict());
		mvc.perform(get(STATIONS + "/documents/" + image).header(ACTOR_HEADER, "approver"))
			.andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
			.andExpect(header().string("X-Content-Type-Options", "nosniff"));

		requests.update(id, 3, new RequestState("rejected", 4, stored.name(), stored.proposalJson(), stored.imageFileId(),
			stored.baremFileId(), stored.latestRevisionId(), stored.latestRevisionHash(), null, "Sai địa chỉ"), Instant.now());
		mvc.perform(json(put(CREATION_REQUESTS + "/" + id + "/draft"), "creator", "{\"version\":4,\"draftRevisionId\":4}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.workflow.state").value("draft"));
		mvc.perform(delete(CREATION_REQUESTS + "/" + id).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value((int) id));
		assertThat(requests.findById(id)).isEmpty();
		assertThat(requests.findActivities(id)).isEmpty();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fuel_station_revision WHERE request_id = ?", Long.class, id))
			.isZero();
	}

	@Test
	void directSubmissionDerivesLitersAndRejectsInvalidConfiguration() throws Exception {
		long barem = uploadBarem("admin", 100);
		String submitted = mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), null,
			proposal(barem, null, "IGAS-DEMO-002", "\"mode\":\"height\",\"heightCm\":10.5", 5000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.version").value(1))
			.andExpect(jsonPath("$.data.revision.no").value(1))
			.andExpect(jsonPath("$.data.workflow.availableActions", contains("revoke", "approve", "reject")))
			.andReturn().getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(submitted, "$.data.id")).longValue();
		var state = requests.findById(id).orElseThrow().state();
		assertThat(state.status()).isEqualTo("pendingApproval");
		assertThat(state.reason()).isEqualTo("Lắp mới");
		assertThat(state.proposalJson()).contains("\"liters\":525").contains("\"heightCm\":10.5");
		assertThat(requests.findRevision(id, state.latestRevisionId()).orElseThrow().proposalJson())
			.isEqualTo(state.proposalJson());

		mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), null,
			proposal(barem, null, "IGAS-DEMO-002", "\"liters\":5000", 3000)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors['tanks[0].currentVolumeLiters'][0].code")
				.value("InternalFuelStationRequest.CurrentVolumeExceedsCapacity"))
			.andExpect(jsonPath("$.fieldErrors['tanks[0].minimumPumpThreshold'][0].code")
				.value("InternalFuelStationRequest.MinimumPumpThresholdNotBelowCapacity"));
		mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), null,
			proposal(barem, null, "IGAS-DEMO-OFFLINE", "\"liters\":250", 5000)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.SensorNotOnline"));
		mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), null,
			proposal(barem, null, "IGAS-DEMO-002", "\"mode\":\"height\",\"heightCm\":101", 5000)))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("FuelTankBarem.HeightAboveRange"));
		mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), "creator",
			proposal(barem, null, "IGAS-DEMO-002", "\"liters\":250", 5000)))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("Document.AccessDenied"));

		long source = requests.insert("admin", new RequestState("confirmed", 2, "Đã duyệt", "{}", null, null, null, null,
			null, null), Instant.parse("2026-04-10T00:00:00Z"));
		stations.insert(new StationSnapshot(source, stations.nextCode(), "inactive", "Đã duyệt", "Hà Nội", 1, null,
			"IGAS-DEMO-001", new BigDecimal("5000"), BigDecimal.ZERO, new BigDecimal("250"), new BigDecimal("800"), "{}"),
			Instant.parse("2026-04-10T00:00:00Z"));
		mvc.perform(json(post(CREATION_REQUESTS + "/submissions"), null,
			proposal(barem, null, "IGAS-DEMO-001", "\"liters\":250", 5000)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.SensorAlreadyLinked"));
	}

	@Test
	void imageUploadSniffsContentAndScopesDownloads() throws Exception {
		long image = uploadImage("creator");
		mvc.perform(get(STATIONS + "/documents/" + image).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(content().bytes(PNG))
			.andExpect(header().string("Content-Disposition", startsWith("inline;")));
		mvc.perform(get(STATIONS + "/documents/" + image).header(ACTOR_HEADER, "viewer"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("Document.AccessDenied"));
		mvc.perform(get(STATIONS + "/documents/999999"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("Document.NotFound"));
		mvc.perform(multipart(STATIONS + "/images").file(new MockMultipartFile("file", "x.png", "image/png",
			"<svg/>".getBytes())))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Document.UnsupportedContentType"));
		mvc.perform(multipart(STATIONS + "/images"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Document.FileRequired"));
		mvc.perform(json(post(CREATION_REQUESTS), "creator", "{\"changes\":{\"imageFileId\":" + image + "}}"))
			.andExpect(status().isOk());
		mvc.perform(json(post(CREATION_REQUESTS), "admin", "{\"changes\":{\"imageFileId\":" + image + "}}"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("Document.AccessDenied"));
	}

	private long uploadBarem(String actor, int maxHeight) throws Exception {
		byte[] bytes = workbook(rows -> {
			rows.add("Chiều cao H (cm)", "Dung tích (lít)");
			for (int height = 0; height <= maxHeight; height++) {
				rows.add(height, height * 50);
			}
		});
		String body = mvc.perform(multipart(STATIONS + "/barem/upload").file(barem("barem.xlsx", bytes)).header(ACTOR_HEADER, actor))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.data.fileDocumentId")).longValue();
	}

	private long uploadImage(String actor) throws Exception {
		String body = mvc.perform(multipart(STATIONS + "/images").file(new MockMultipartFile("file", "anh.png",
			"application/octet-stream", PNG)).header(ACTOR_HEADER, actor))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.imageUrl").isString())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.data.fileDocumentId")).longValue();
	}

	private static String proposal(long barem, Long image, String sensor, String threshold, int capacity) {
		return """
			{"name":"Cây dầu Hà Đông","location":{"address":{"fullAddress":"Hà Đông, Hà Nội"}},
			 "representativeEmployeeId":1,"imageFileId":%s,"note":"Ghi chú","reason":"Lắp mới",
			 "poTriggerConfig":{"averageDailyDispensingLiters":100,"supplierLeadTimeDays":3,"minimumStockLiters":500},
			 "tanks":[{"operation":"added","capacityLiters":%d,"sensor":{"vendor":"igas","externalSensorKey":"%s"},
			   "baremFileId":%d,"minimumPumpThreshold":{%s}}]}
			""".formatted(image, capacity, sensor, barem, threshold);
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String actor, String body) {
		if (actor != null) {
			request.header(ACTOR_HEADER, actor);
		}
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static MockMultipartFile barem(String name, byte[] bytes) {
		return new MockMultipartFile("file", name, XLSX.toString(), bytes);
	}

	private static byte[] workbook(java.util.function.Consumer<Rows> populate) throws IOException {
		try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
			populate.accept(new Rows(workbook.createSheet("Barem")));
			workbook.write(output);
			return output.toByteArray();
		}
	}

	private record Rows(org.apache.poi.ss.usermodel.Sheet sheet) {
		void add(Object height, Object volume) {
			var row = sheet.createRow(sheet.getPhysicalNumberOfRows());
			Object[] values = {height, volume};
			for (int index = 0; index < values.length; index++) {
				switch (values[index]) {
					case Number number -> row.createCell(index).setCellValue(number.doubleValue());
					case String text -> row.createCell(index).setCellValue(text);
					default -> throw new IllegalArgumentException();
				}
			}
		}
	}
}
