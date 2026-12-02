package com.orca.backend.features.fuelstation;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.CREATION_REQUESTS;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Address;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Location;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.PoInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.SensorInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.TankInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.ThresholdInput;
import com.orca.backend.features.fuelstation.dto.request.FuelStationDecisionRequest;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.NewDocument;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository.StationSnapshot;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationDecisionService;

import tools.jackson.databind.json.JsonMapper;

/** Not transactional: decisions and bulk rows must commit (or roll back) in their own transactions. */
@SpringBootTest
@AutoConfigureMockMvc
class FuelDecisionApiTest {

	private static final Instant CREATED = Instant.parse("2026-04-10T08:00:00Z");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private FuelStationRequestRepository requests;
	@Autowired
	private FuelStationRepository stations;
	@Autowired
	private FuelDocumentRepository documents;
	@Autowired
	private FuelStationDecisionService decisions;
	@Autowired
	private FuelStationActorResolver identity;
	@Autowired
	private TransactionTemplate transactions;
	@Autowired
	private JsonMapper json;
	@Autowired
	private JdbcTemplate jdbc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String mysqlUrl = System.getenv("ORCA_FUEL_TEST_MYSQL_URL");
		registry.add("spring.datasource.url", () -> mysqlUrl == null
			? "jdbc:h2:mem:orca_fuel_decision_test;MODE=MySQL" : mysqlUrl);
		registry.add("spring.datasource.username", () -> mysqlUrl == null ? "sa" : "root");
		registry.add("spring.datasource.password", () -> "");
	}

	@BeforeEach
	void clean() {
		for (String table : List.of("internal_fuel_station", "fuel_station_activity", "fuel_station_revision",
			"fuel_station_request", "fuel_station_document")) {
			jdbc.update("DELETE FROM " + table);
		}
		jdbc.update("UPDATE fuel_station_code_sequence SET `last_value` = 0");
	}

	@Test
	void approvalFreezesOneInactiveOfficialStationFromTheSubmittedRevision() throws Exception {
		long id = pending("creator", "IGAS-DEMO-001");
		requests.appendActivity(id, "creator", "submit", "pendingApproval", null, CREATED);

		decide("approve", id, "approver", "{\"version\":2}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.id").value((int) id))
			.andExpect(jsonPath("$.data.version").value(3))
			.andExpect(jsonPath("$.data.draftRevisionId").value(nullValue()))
			.andExpect(jsonPath("$.data.revision").value(nullValue()))
			.andExpect(jsonPath("$.data.workflow.state").value("confirmed"))
			.andExpect(jsonPath("$.data.workflow.availableActions", empty()))
			.andExpect(jsonPath("$.data.officialStationId").isNumber());
		long stationId = requests.findById(id).orElseThrow().state().officialStationId();
		var station = stations.findById(stationId).orElseThrow().snapshot();
		assertThat(station.code()).isEqualTo("CD-DEMO-01");
		assertThat(station.status()).isEqualTo("inactive");
		assertThat(station.sourceRequestId()).isEqualTo(id);
		assertThat(station.name()).isEqualTo("Cây dầu đã gửi");
		assertThat(station.currentFuelLiters()).isEqualByComparingTo("2000");
		assertThat(station.minimumPumpThresholdLiters()).isEqualByComparingTo("250");
		assertThat(station.poTriggerLiters()).isEqualByComparingTo("800");

		decide("approve", id, "admin", "{}")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.InvalidTransition"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_fuel_station", Long.class)).isEqualTo(1);

		mvc.perform(get(REQUESTS + "/" + id).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.requestCode").value("YC-CD-" + id))
			.andExpect(jsonPath("$.data.code").value("CD-DEMO-01"))
			.andExpect(jsonPath("$.data.status").value("confirmed"))
			.andExpect(jsonPath("$.data.facilityId").value((int) stationId))
			.andExpect(jsonPath("$.data.availableActions", empty()))
			.andExpect(jsonPath("$.data.name").value("Bản nháp hiện tại"));
		mvc.perform(get(STATIONS + "/" + stationId).header(ACTOR_HEADER, "viewer"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.id").value((int) stationId))
			.andExpect(jsonPath("$.data.facilityId").value((int) stationId))
			.andExpect(jsonPath("$.data.code").value("CD-DEMO-01"))
			.andExpect(jsonPath("$.data.status").value("inactive"))
			.andExpect(jsonPath("$.data.sourceRequestId").value((int) id))
			.andExpect(jsonPath("$.data.name").value("Cây dầu đã gửi"))
			.andExpect(jsonPath("$.data.location.address.fullAddress").value("Hà Đông, Hà Nội"))
			.andExpect(jsonPath("$.data.representative.employeeCode").value("NV-DEMO-001"))
			.andExpect(jsonPath("$.data.poTriggerConfig.triggerLiters").value(800))
			.andExpect(jsonPath("$.data.totalCapacityLiters").value(5000))
			.andExpect(jsonPath("$.data.currentVolumeLiters").value(2000))
			.andExpect(jsonPath("$.data.tanks", hasSize(1)))
			.andExpect(jsonPath("$.data.tanks[0].name").value("Bể 1"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.externalSensorKey").value("IGAS-DEMO-001"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.vendor").value("igas"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.sensorExternalId").value("IGAS-DEMO-001"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.status").value("connected"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.messageCode").value("sensorReachable"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.lastHeightCm").value(40))
			.andExpect(jsonPath("$.data.tanks[0].sensor.lastVolumeLiters").value(2000))
			.andExpect(jsonPath("$.data.tanks[0].sensor.isLinked").value(true))
			.andExpect(jsonPath("$.data.tanks[0].barem.sourceFileName").value("barem.xlsx"))
			.andExpect(jsonPath("$.data.tanks[0].barem.pointCount").value(2))
			.andExpect(jsonPath("$.data.tanks[0].barem.maxVolumeLiters").value(5000))
			.andExpect(jsonPath("$.data.tanks[0].minimumPumpThreshold.mode").value("liters"))
			.andExpect(jsonPath("$.data.tanks[0].minimumPumpThreshold.liters").value(250));
		mvc.perform(get(REQUESTS + "/" + id + "/activity-history"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data[*].action", contains("approve", "submit")))
			.andExpect(jsonPath("$.data[0].status").value("confirmed"))
			.andExpect(jsonPath("$.data[0].actorId").value(3))
			.andExpect(jsonPath("$.data[0].actorName").value("Người phê duyệt"))
			.andExpect(jsonPath("$.data[0].occurredAtUtc").isString());
		mvc.perform(get(STATIONS + "/999999"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("InternalFuelStation.NotFound"));
	}

	@Test
	void rejectRevokeAndVersionRulesFollowTheLifecycle() throws Exception {
		long id = pending("creator", "IGAS-DEMO-001");
		decide("approve", id, "creator", "{}").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
		decide("reject", id, "viewer", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		decide("approve", id, "approver", "{\"version\":1}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.VersionConflict"));
		decide("reject", id, "approver", "{\"reason\":\"   \"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.reason[0].code").value("InternalFuelStationRequest.ReasonRequired"));
		decide("reject", id, "approver", "{\"reason\":\"" + "x".repeat(1001) + "\"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.reason[0].code").value("InternalFuelStationRequest.ReasonTooLong"));
		decide("approve", id, "approver", "{\"version\":0}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.version[0].code").value("InternalFuelStationRequest.VersionInvalid"));
		decide("approve", id, "approver", "{").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"));

		decide("reject", id, "approver", "{\"version\":2,\"reason\":\" Thiếu barem \"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.version").value(3))
			.andExpect(jsonPath("$.data.draftRevisionId").value(3))
			.andExpect(jsonPath("$.data.workflow.state").value("rejected"))
			.andExpect(jsonPath("$.data.workflow.availableActions", empty()))
			.andExpect(jsonPath("$.data.officialStationId").value(nullValue()));
		mvc.perform(get(REQUESTS + "/" + id).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("rejected"))
			.andExpect(jsonPath("$.data.reason").value("Thiếu barem"))
			.andExpect(jsonPath("$.data.code").value(nullValue()))
			.andExpect(jsonPath("$.data.availableActions", contains("update", "submit", "delete")));
		mvc.perform(get(REQUESTS + "/" + id + "/draft").header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.draftRevisionId").value(3));
		mvc.perform(get(REQUESTS + "/" + id + "/draft").header(ACTOR_HEADER, "approver"))
			.andExpect(status().isForbidden());
		mvc.perform(get(REQUESTS + "/" + id + "/activity-history").header(ACTOR_HEADER, "viewer"))
			.andExpect(status().isForbidden());
		mvc.perform(get(REQUESTS + "/" + id + "/activity-history"))
			.andExpect(jsonPath("$.data[0].action").value("reject"))
			.andExpect(jsonPath("$.data[0].reason").value("Thiếu barem"));

		long other = pending("creator", "IGAS-DEMO-002");
		mvc.perform(get(REQUESTS + "/" + other + "/draft").header(ACTOR_HEADER, "creator"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.InvalidTransition"));
		mvc.perform(get(REQUESTS + "/" + other).header(ACTOR_HEADER, "creator"))
			.andExpect(jsonPath("$.data.availableActions", contains("revoke")));
		decide("revoke", other, "admin", "{}").andExpect(status().isForbidden());
		decide("revoke", other, "creator", "{\"version\":2,\"reason\":\"Sửa lại\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.workflow.state").value("revoked"))
			.andExpect(jsonPath("$.data.workflow.availableActions", contains("update", "submit", "delete")));
		decide("revoke", other, "creator", "{}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.InvalidTransition"));
		decide("revoke", other, "creator", "{\"reason\":\"" + "x".repeat(1001) + "\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.reason[0].code").value("InternalFuelStationRequest.RevocationReasonTooLong"));
		assertThat(requests.findActivities(other)).singleElement().satisfies(activity -> {
			assertThat(activity.action()).isEqualTo("revoke");
			assertThat(activity.actorId()).isEqualTo("creator");
			assertThat(activity.status()).isEqualTo("revoked");
		});

		long draft = request("creator", "draft", 1, proposal("Nháp riêng", "IGAS-DEMO-002"), null);
		decide("approve", draft, "approver", "{}").andExpect(status().isNotFound())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.NotFound"));
		mvc.perform(get(REQUESTS + "/" + draft).header(ACTOR_HEADER, "approver")).andExpect(status().isNotFound());
		mvc.perform(get(REQUESTS + "/" + draft + "/draft").header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.name").value("Nháp riêng"))
			.andExpect(jsonPath("$.data.tanks[0].currentVolumeLiters").value(3250))
			.andExpect(jsonPath("$.data.tanks[0].sensor.externalSensorKey").value("IGAS-DEMO-002"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.lastVolumeLiters").value(3250))
			.andExpect(jsonPath("$.data.tanks[0].sensor.isLinked").value(false));
		long unknownSensor = request("creator", "draft", 1, proposal("Cảm biến lạ", "UNKNOWN-SENSOR"), null);
		mvc.perform(get(REQUESTS + "/" + unknownSensor).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.tanks[0].sensor.vendor").value("igas"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.externalSensorKey").value("UNKNOWN-SENSOR"))
			.andExpect(jsonPath("$.data.tanks[0].sensor.status").doesNotExist())
			.andExpect(jsonPath("$.data.tanks[0].currentVolumeLiters").value(nullValue()));
		decide("approve", 999999, "approver", "{}").andExpect(status().isNotFound());
		long partial = request("creator", "draft", 1,
			"{\"name\":\"Nháp dở\",\"poTriggerConfig\":{\"averageDailyDispensingLiters\":100}}", null);
		mvc.perform(get(REQUESTS + "/" + partial + "/draft").header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.poTriggerConfig.averageDailyDispensingLiters").value(100))
			.andExpect(jsonPath("$.data.poTriggerConfig.triggerLiters").value(nullValue()))
			.andExpect(jsonPath("$.data.totalCapacityLiters").value(nullValue()))
			.andExpect(jsonPath("$.data.tanks", empty()));
	}

	@Test
	void sensorConflictRollsBackTheWholeApproval() throws Exception {
		long existingSource = request("admin", "confirmed", 1, "{}", null);
		transactions.executeWithoutResult(_ -> stations.insert(new StationSnapshot(existingSource, stations.nextCode(),
			"inactive", "Đã có", "Hà Nội", 1, null, "IGAS-DEMO-001", new BigDecimal("5000"), BigDecimal.ZERO,
			new BigDecimal("250"), new BigDecimal("800"), "{}"), CREATED));
		long id = pending("creator", "IGAS-DEMO-001");

		decide("approve", id, "approver", "{}")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.errorCode").value("InternalFuelStationRequest.SensorAlreadyLinked"));
		var state = requests.findById(id).orElseThrow().state();
		assertThat(state.status()).isEqualTo("pendingApproval");
		assertThat(state.version()).isEqualTo(2);
		assertThat(state.officialStationId()).isNull();
		assertThat(requests.findActivities(id)).isEmpty();
		assertThat(jdbc.queryForObject("SELECT `last_value` FROM fuel_station_code_sequence", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_fuel_station", Long.class)).isEqualTo(1);
	}

	@Test
	void concurrentApprovalsCreateExactlyOneOfficialStation() throws Exception {
		long id = pending("creator", "IGAS-DEMO-001");
		var approver = identity.resolve("approver");
		var start = new CountDownLatch(1);
		Callable<String> attempt = () -> {
			start.await();
			try {
				decisions.approve(approver, id, new FuelStationDecisionRequest(null, null));
				return "ok";
			} catch (FuelStationException error) {
				return error.code();
			}
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var first = pool.submit(attempt);
			var second = pool.submit(attempt);
			start.countDown();
			assertThat(List.of(first.get(), second.get()))
				.containsExactlyInAnyOrder("ok", "InternalFuelStationRequest.InvalidTransition");
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_fuel_station WHERE source_request_id = ?",
			Long.class, id)).isEqualTo(1);
	}

	@Test
	void bulkDecisionsRevalidateAndCommitEachRow() throws Exception {
		long first = pending("creator", "IGAS-DEMO-001");
		long linkedSensor = pending("admin", "IGAS-DEMO-001");
		long rejected = request("creator", "rejected", 3, proposal("Đã từ chối", "IGAS-DEMO-002"), null);
		long hiddenDraft = request("creator", "draft", 1, proposal("Nháp", "IGAS-DEMO-002"), null);

		bulk("approver", "{\"action\":\"approve\",\"ids\":[" + first + "," + linkedSensor + "," + rejected + ","
			+ hiddenDraft + ",999999," + first + "]}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalCount").value(5))
			.andExpect(jsonPath("$.data.succeededCount").value(1))
			.andExpect(jsonPath("$.data.skippedCount").value(4))
			.andExpect(jsonPath("$.data.succeededIds", contains((int) first)))
			.andExpect(jsonPath("$.data.skipped[0].id").value((int) linkedSensor))
			.andExpect(jsonPath("$.data.skipped[0].code").value("YC-CD-" + linkedSensor))
			.andExpect(jsonPath("$.data.skipped[0].status").value("pendingApproval"))
			.andExpect(jsonPath("$.data.skipped[0].errorCode").value("InternalFuelStationRequest.SensorAlreadyLinked"))
			.andExpect(jsonPath("$.data.skipped[1].status").value("rejected"))
			.andExpect(jsonPath("$.data.skipped[1].errorCode").value("InternalFuelStationRequest.InvalidTransition"))
			.andExpect(jsonPath("$.data.skipped[2].id").value((int) hiddenDraft))
			.andExpect(jsonPath("$.data.skipped[2].status").value(nullValue()))
			.andExpect(jsonPath("$.data.skipped[2].code").value(nullValue()))
			.andExpect(jsonPath("$.data.skipped[3].errorCode").value("InternalFuelStationRequest.NotFound"));
		assertThat(requests.findById(first).orElseThrow().state().status()).isEqualTo("confirmed");
		assertThat(requests.findById(linkedSensor).orElseThrow().state().status()).isEqualTo("pendingApproval");

		long second = pending("creator", "IGAS-DEMO-002");
		long excluded = pending("creator", "IGAS-DEMO-002");
		bulk("approver", "{\"action\":\"reject\",\"allMatching\":true}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.reason[0].code").value("InternalFuelStationRequest.ReasonRequired"));
		bulk("approver", "{\"action\":\"reject\",\"allMatching\":true,\"filters\":{\"createdById\":2},\"excludedIds\":["
			+ excluded + "],\"reason\":\"Sai cảm biến\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalCount").value(1))
			.andExpect(jsonPath("$.data.succeededIds", contains((int) second)))
			.andExpect(jsonPath("$.data.skipped", empty()));
		var rejectedState = requests.findById(second).orElseThrow().state();
		assertThat(rejectedState.status()).isEqualTo("rejected");
		assertThat(rejectedState.reason()).isEqualTo("Sai cảm biến");
		assertThat(requests.findById(excluded).orElseThrow().state().status()).isEqualTo("pendingApproval");
		assertThat(requests.findActivities(second)).singleElement()
			.satisfies(activity -> assertThat(activity.action()).isEqualTo("reject"));

		bulk("creator", "{\"action\":\"approve\",\"ids\":[" + excluded + "]}").andExpect(status().isForbidden());
		bulk("approver", "{\"action\":\"delete\",\"ids\":[" + excluded + "]}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.action[0].code").value("Validation.Failed"));
		bulk("approver", "{\"action\":\"approve\",\"ids\":[]}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.ids[0].code").value("Validation.Failed"));
		bulk("approver", "{\"action\":\"approve\",\"ids\":[0]}").andExpect(status().isBadRequest());
		List<String> many = new ArrayList<>();
		for (int index = 1; index <= 5001; index++) {
			many.add(Integer.toString(index));
		}
		bulk("approver", "{\"action\":\"approve\",\"ids\":[" + String.join(",", many) + "]}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.ids[0].metadata.maxCount").value(5000));
	}

	@Test
	void bulkListsAtMostFiftySkippedRows() throws Exception {
		jdbc.batchUpdate("""
			INSERT INTO fuel_station_request (owner_id, status, version, name, proposal_json, created_at, updated_at)
			VALUES ('creator', 'rejected', 2, 'Đã xử lý', '{}', '2026-04-10 00:00:00', '2026-04-10 00:00:00')
			""", java.util.Collections.nCopies(60, new Object[0]));
		List<Long> ids = jdbc.queryForList("SELECT id FROM fuel_station_request", Long.class);
		bulk("approver", "{\"action\":\"approve\",\"ids\":" + ids + "}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalCount").value(60))
			.andExpect(jsonPath("$.data.succeededCount").value(0))
			.andExpect(jsonPath("$.data.skippedCount").value(60))
			.andExpect(jsonPath("$.data.skipped", hasSize(50)))
			.andExpect(jsonPath("$.data.skipped[0].code", matchesPattern("YC-CD-\\d+")));
	}

	private ResultActions decide(String action, long id, String actor, String body) throws Exception {
		String path = "revoke".equals(action) ? CREATION_REQUESTS + "/" + id + "/revoke" : REQUESTS + "/" + id + "/" + action;
		return mvc.perform(post(path).header(ACTOR_HEADER, actor).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions bulk(String actor, String body) throws Exception {
		return mvc.perform(post(REQUESTS + "/bulk-actions").header(ACTOR_HEADER, actor)
			.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** A pending request at version 2 whose stored proposal differs from the submitted revision. */
	private long pending(String owner, String sensor) {
		String submitted = proposal("Cây dầu đã gửi", sensor);
		long id = request(owner, "pendingApproval", 2, proposal("Bản nháp hiện tại", sensor), null);
		transactions.executeWithoutResult(_ -> {
			var revision = requests.appendRevision(id, submitted, "hash-" + id, CREATED);
			var state = requests.findById(id).orElseThrow().state();
			long barem = json.readValue(submitted, FuelStationProposalDto.class).baremFileId();
			requests.update(id, 2, new RequestState(state.status(), 2, state.name(), state.proposalJson(),
				state.imageFileId(), barem, revision.id(), revision.revisionHash(), null, null), CREATED);
		});
		return id;
	}

	private long request(String owner, String status, int version, String proposalJson, Long stationId) {
		return requests.insert(owner, new RequestState(status, version, "Yêu cầu", proposalJson, null, null, null, null,
			stationId, null), CREATED);
	}

	private String proposal(String name, String sensor) {
		long barem = documents.insert(new NewDocument("creator", FuelDocumentRepository.BAREM, "barem.xlsx",
			"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[] {1}, "hash",
			json.writeValueAsString(List.of(new FuelBaremPointDto(1, BigDecimal.ZERO, BigDecimal.ZERO),
				new FuelBaremPointDto(2, new BigDecimal("100"), new BigDecimal("5000")))),
			CREATED, CREATED.plusSeconds(86_400)));
		var tank = new TankInput("added", null, "Bể 1", new BigDecimal("5000"), new SensorInput("igas", sensor), barem,
			new ThresholdInput("liters", new BigDecimal("250"), null));
		return json.writeValueAsString(new FuelStationProposalDto(name, new Location(new Address(null, "Hà Đông, Hà Nội")), 1L, null,
			"Ghi chú", new PoInput(new BigDecimal("100"), 3, new BigDecimal("500")), List.of(tank), null));
	}
}
