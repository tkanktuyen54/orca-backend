# Cây dầu nội bộ backend handoff

The [published API contract](internal-fuel-stations-api.md) defines the wire format. All packages below are relative to `com.orca.backend.features.fuelstation`.

## Package layout

Resource controllers live in `.controller`, workflow logic in `.service`, and JDBC persistence in `.repository`. Endpoint inputs and outputs use named records in `.dto.request` and `.dto.response`. Shared types such as `FuelStationProposalDto` live in `.dto`. The feature's scoped exception handler lives in `.exception`.

Use `Controller` for HTTP handlers, `Service` for use cases, `Repository` for JDBC access, and `Request`, `Response` or `Dto` for payload records. A `Resolver` finds and validates an actor or reading, a `Factory` builds a response or snapshot, and an `Exporter` writes list workbooks. `FuelBaremCurveModel` represents the calibration curve and calculates volume from height.

## Endpoint ownership

| Workflow | Controller | Routes |
| --- | --- | --- |
| Official station | `FuelStationController` | `GET S`, `GET S/{id}`, `POST S/exports` |
| Request list and export | `FuelStationRequestListController` | `GET R`, `POST R/exports` |
| Shared lookup fixtures | `FuelStationLookupController` | `GET S/lookups`, `GET S/sensors/igas/options` |
| Create and edit | `FuelStationCreationRequestController` | Draft creation, edit, submission, owner revoke and delete under `C`. |
| Station assets | `FuelStationAssetController` | iGAS check, barem upload/preview/template, image upload and document download under `S`. |
| Request detail and history | `FuelStationRequestController` | `GET R/{id}`, `GET R/{id}/draft`, `GET R/{id}/activity-history` |
| Approval and rejection | `FuelStationDecisionController` | `POST R/{id}/approve`, `POST R/{id}/reject`. |
| Bulk decisions | `FuelStationBulkActionController` | `POST R/bulk-actions`. Each row uses the single-row decision service and runs in its own transaction. |

`S`, `R`, and `C` correspond to `FuelStationApiContract.STATIONS`, `REQUESTS`, and `CREATION_REQUESTS`. Use `@FuelStationEndpoint` on each controller, bind `FuelStationApiContract.ACTOR_HEADER` with `required = false`, and call `FuelStationActorResolver.resolve(String header)` on each route. This annotation scopes the error advice and the `orca.fuel-stations.local-enabled` property to fuel controllers.

## Identity, lookups and responses

```java
// service.FuelStationActorResolver
Actor resolve(String header)
static Optional<Actor> findActor(String ownerId)

// service.FuelStationActorResolver.Actor
record Actor(long id, String key, String name, FuelStationPermissionsDto permissions)
boolean owns(String ownerId)
List<String> ownerKeys()
void requireView()
void requireRequests()
void requireCreate()
void requireApprove()
void requireOwner(String ownerId)

// service.FuelRequestPolicy
static void requireVisible(Actor actor, String ownerId, String status)
static String requestCode(long id)
static boolean editable(String status)
static Long draftRevisionId(String status, int version)
static List<String> availableActions(Actor actor, String ownerId, String status)

// service.FuelStationLookupService
static Optional<FuelRepresentativeResponse> representative(long id)
static Optional<Sensor> sensor(String externalId)
record Sensor(String sensorExternalId, String code, String name, boolean online, BigDecimal heightCm)

// FuelStationApiContract
static String documentUrl(Long id)
static String requestDetailUrl(long id)

// controller.FuelStationResponseFactory
static <T> FuelStationSuccessResponse<T> success(T data)
static ResponseEntity<byte[]> workbook(String fileName, byte[] contents)

// exception.FuelStationException extends RuntimeException
FuelStationException(HttpStatus status, String code, String type, String message, Map<String, List<FieldError>> fieldErrors)
static FuelStationException validation(String field, String code, String message, Map<String, ?> metadata)
static FuelStationException invalidParameter(String field, String message)
static FuelStationException forbidden()
static FuelStationException notFound(String code, String message)
static FuelStationException conflict(String code, String message)
HttpStatus status()
String code()
```

Use `actor.key()` for `owner_id` and `actor_id` writes and `actor.id()` for numeric JSON IDs. The readers also recognize the numeric actor ID stored as text. `requestCode(id)` is `YC-CD-<id>` and `businessRequestId` is the request ID. `draftRevisionId` is the positive, request-scoped `version` while a request is editable and `null` otherwise. Keep the submitted revision ID and hash in their own fields.

## Persistence

These Spring repositories pass through the proposal and barem points JSON. Use `FuelStationProposalDto` for request proposal JSON and `List<FuelBaremPointDto>` for parsed barem points JSON. The feature encodes SQL timestamps as UTC wall-clock values.

`FuelStationListRepository` returns database records. `FuelStationListService` maps them to response rows, including display names, available actions and URLs.

```java
// FuelStationRequestRepository
Optional<RequestRecord> findById(long id)
Optional<RequestRecord> lockById(long id)
long insert(String ownerId, RequestState state, Instant now)
boolean update(long id, int expectedVersion, RequestState state, Instant now)
boolean delete(long id, int expectedVersion)
void deleteHistory(long requestId)
Optional<SubmittedRevision> findRevision(long requestId, long revisionId)
FuelStationRevisionResponse appendRevision(long requestId, String proposalJson, String hash, Instant submittedAt)
void appendActivity(long requestId, String actorId, String action, String status, String reason, Instant now)
List<ActivityRecord> findActivities(long requestId)
record RequestState(String status, int version, String name, String proposalJson, Long imageFileId,
    Long baremFileId, Long latestRevisionId, String latestRevisionHash, Long officialStationId, String reason)
record RequestRecord(long id, String ownerId, RequestState state, Instant createdAt, Instant updatedAt)
record SubmittedRevision(FuelStationRevisionResponse revision, String proposalJson)
record ActivityRecord(String actorId, String action, String status, String reason, Instant occurredAt)

// FuelStationRepository
Optional<StationRecord> findById(long id)
boolean isSensorLinked(String externalSensorId)
Optional<LinkedBarem> findLinkedBarem(String sensorExternalId)
String nextCode()
long insert(StationSnapshot snapshot, Instant now)
record StationSnapshot(long sourceRequestId, String code, String status, String name, String address,
    long representativeId, Long imageFileId, String sensorExternalId, BigDecimal capacityLiters,
    BigDecimal currentFuelLiters, BigDecimal minimumPumpThresholdLiters, BigDecimal poTriggerLiters, String proposalJson)
record StationRecord(long id, StationSnapshot snapshot, Instant createdAt, Instant updatedAt)

// FuelDocumentRepository
long insert(NewDocument document)
Optional<DocumentMetadata> findMetadata(long id)
Optional<byte[]> readContent(long id)
DocumentUsage findUsage(long id)
record NewDocument(String ownerId, String kind, String originalName, String mediaType, byte[] bytes,
    String contentHash, String pointsJson, Instant uploadedAt, Instant expiresAt)
record DocumentMetadata(long id, String ownerId, String kind, String originalName, String mediaType,
    long size, String contentHash, String pointsJson, Instant uploadedAt, Instant expiresAt)
record RequestReference(String ownerId, String status)
record DocumentUsage(List<RequestReference> requests, boolean official) // includes referenced()

// FuelStationListRepository
List<Long> findPendingRequestTargets(Actor actor, FuelStationListFilterRequest filters, Set<Long> excludedIds, int limit)
```

Mutation services own `@Transactional` boundaries. Lock existing requests before validating a mutation and before appending a revision. Start at version `1`, increment on state changes or edits, and check the result of a conditional update or delete. Inserts and updates carry the list projection (`name`, image and barem IDs) alongside proposal JSON. Use `nextCode()` inside the approval transaction alongside the official insert and the request update. V2 enforces one official station per source request and unique sensor links. Treat a concurrent sensor claim as `InternalFuelStationRequest.SensorAlreadyLinked`.

Document downloads need permissions and expiry checks before calling `readContent`. `findMetadata` omits bytes. `findUsage` returns current request associations and usage by an official station, including a barem referenced by its source request. Association visibility is governed by `FuelRequestPolicy.requireVisible`. An official association uses `requireView`.

Bulk can pass `5001` to `findPendingRequestTargets` to detect results over the 5,000-row limit. The reader intersects the list filters and explicit exclusions with `pendingApproval` and requires approval permission. The decision service must recheck the row before each write.
