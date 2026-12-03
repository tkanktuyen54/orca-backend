# Cây dầu nội bộ API

Orca local contract for UC12.04.01–03. All paths below are relative to `/api/fuel-management/v1`. The JSON response envelope is `{"isSuccess":true,"data":...}`. Identifiers are positive JSON integers, dates are ISO 8601 UTC, status/action enums are camelCase, volumes are liters and heights are centimeters.

## Identity and lookups

Use the optional `X-Fuel-Actor` header on all requests. The local, single-branch fixture defaults to `admin` (create + approve). Alternate identities are `creator` (create), `approver` (approve) and `viewer` (read only). Each is a distinct actor. The server enforces capabilities and request ownership, including draft visibility. This header is a local substitute for ERP identity, branch scoping and authorization. Disable the local module via `orca.fuel-stations.local-enabled=false` in environments without trusted identity. There is no production ERP or vendor connection.

| Method and path | Data |
| --- | --- |
| GET `/internal-fuel-stations/lookups` | `{branchCode, actor:{id,name}, permissions:{view,create,approve}, representatives:[{employeeId,employeeCode,fullName,positionTitle,avatarUrl}], sensorMode:"local"}` |
| GET `/internal-fuel-stations/sensors/igas/options` | Array of `{sensorExternalId,code,name}` for demo sensors not linked to an official station. Repeatable fixtures include `IGAS-DEMO-001` and `IGAS-DEMO-002` (online), `IGAS-DEMO-OFFLINE` (offline) and `IGAS-DEMO-NO-READING` (online without readings). |

## Read and export

`S` = `/internal-fuel-stations`; `R` = `/internal-fuel-station-requests`; `C` = `/internal-fuel-station-creation-requests`.

| Method and path | Data |
| --- | --- |
| GET `S` | `{items,totalCount,page,pageSize}`. Each item has `id,code,name,status,address,representativeId,representativeName,representativeCode,imageUrl,currentFuelLiters,totalCapacityLiters,minimumPumpThresholdLiters,poTriggerLiters,createdAtUtc`. |
| GET `S/{id}` | Official profile with `id,facilityId,code,status,sourceRequestId` plus the profile fields below. `facilityId` and `id` identify the same local station. |
| GET `R` | `{items,totalCount,page,pageSize,pendingCount}`. Each row has `id,businessRequestId,code,name,status,workflowState,version,createdById,createdByDisplayName,createdByUsername,createdAtUtc,updatedAtUtc,availableActions,detailUrl`. `createdByUsername` is the creator account key (demo username such as `creator`) from the owner resolved by `FuelStationActorResolver`, not an ERP employee code; older backends omit it, so clients treat it as optional. Pending count ignores filters. |
| GET `R/{id}`, `R/{id}/draft` | Request profile with `id,businessRequestId,requestCode,code,status,workflowState,version,draftRevisionId,latestRevisionId,latestRevisionHash,officialStationId,facilityId,reason,createdById,createdByDisplayName,createdAtUtc,updatedAtUtc,availableActions,detailUrl`. The draft route returns the same shape for an editable owner. |
| GET `R/{id}/activity-history` | Array of newest-first `{action,status,actorId,actorName,reason,occurredAtUtc}`. |
| POST `S/exports`, `R/exports` | JSON body of list filters or `{}`. Synchronous Excel download (`.xlsx`), all matching rows up to 5,000. |

Profiles include `name,location:{address:{addressLine1,fullAddress}},representative,note,imageFileId,imageUrl,poTriggerConfig,totalCapacityLiters,currentVolumeLiters,tanks`. `representative` uses the lookup shape; `poTriggerConfig` echoes inputs and adds `triggerLiters`. Each tank has `id,code,name,capacityLiters,currentVolumeLiters,isActive,sensor,barem,minimumPumpThreshold`. A tank sensor uses the check fields below and additionally `externalSensorKey`; tank barem summarizes `sourceFileDocumentId,sourceFileName,pointCount,minHeightCm,maxHeightCm,minVolumeLiters,maxVolumeLiters`. Threshold response is `{mode,liters,heightCm}`. Draft fields may be null or absent. A request `code` is the official code only after approval; request rows use the separate `requestCode` (returned as row `code` too).

Lists use one-based `page` (1) and `pageSize` (20, max 100), ordered by updated time then ID descending. Common query/body filters: `search,status`. Official filters: `representativeId,address,currentFuelLiters,totalCapacityLiters,minimumPumpThresholdLiters,poTriggerLiters` (exact numeric matches). Request filters: `createdById,createdFrom,createdTo` (ISO calendar date, inclusive; UTC), and `includeApproved=true` for history. Explicit `status=confirmed` also includes approved requests. Default request list omits those rows because list §3.2 explicitly hides them while lifecycle preserves approved details. Only create/approve actors can access requests. Drafts are owner-only.

## Write and transition

| Method and path | Body | Data |
| --- | --- | --- |
| POST `C` | `{changes:ProfileInput}` (partial, may be empty) | Mutation |
| PUT `C/{id}/draft` | `{version,draftRevisionId,changes:ProfileInput}` | Mutation |
| POST `C/submissions` | Complete flat `ProfileInput` plus optional `reason` | Mutation |
| POST `C/{id}/submit` | `{version,draftRevisionId,changes?:ProfileInput}` | Mutation |
| POST `C/{id}/revoke` | `{version?,reason?}` | Mutation |
| POST `R/{id}/approve`, `R/{id}/reject` | `{version?,reason?}`; reason required for reject | Mutation |
| DELETE `C/{id}` | No body | `{id}` |
| POST `R/bulk-actions` | `{action:"approve" or "reject",ids?:number[],allMatching?:boolean,filters?:RequestFilters,excludedIds?:number[],reason?}` | `{totalCount,succeededCount,skippedCount,succeededIds,skipped:[{id,code,status,errorCode}]}`, at most 50 skipped details. Select IDs or all matching pending records, at most 5,000. Revalidate and commit per row. |

Mutation = `{id,version,draftRevisionId,revision,workflow:{state,availableActions},officialStationId}`. Submitted revision = `{id,no,revisionHash,submittedAtUtc}`; null on other mutations. Echo the latest version and draft revision ID returned by the server for edits and submits. Sending changes replaces the proposal, and omitting changes on submit uses the stored proposal.

```json
{
  "name": "Cây dầu Hà Đông",
  "location": {"address": {"fullAddress": "Hà Đông, Hà Nội"}},
  "representativeEmployeeId": 1,
  "imageFileId": null,
  "note": "Optional",
  "poTriggerConfig": {"averageDailyDispensingLiters": 100, "supplierLeadTimeDays": 3, "minimumStockLiters": 500},
  "tanks": [{
    "operation": "added", "tankId": null, "name": "Bể 1", "capacityLiters": 5000,
    "sensor": {"vendor": "igas", "externalSensorKey": "IGAS-DEMO-001"},
    "baremFileId": 1, "minimumPumpThreshold": {"mode": "liters", "liters": 250}
  }]
}
```

Orca supports one tank for this wizard. Omit its name to use `Bể 1`. Use `mode:"height",heightCm` to derive the stored liters from the curve. Backend derives current liters from the attached curve and the sensor height. Submit requires complete basic, sensor, barem and capacity/PO inputs, name up to 40 characters, note up to 1,000, positive capacity, and nonnegative amounts. Current liters cannot exceed capacity and pumping threshold must be below capacity. PO trigger = average daily dispensing × lead time in days + minimum stock. Use `POST S/images` with multipart `file` for a local image; response `{fileDocumentId,imageUrl}`. Barem and image contents are fetched at `GET S/documents/{id}` (owner or permitted associated record).

Request states: `draft → pendingApproval → confirmed | rejected | revoked`. Owners may update, submit or delete draft/rejected/revoked requests; saving a corrected draft returns it to `draft`. Only the owner may revoke pending, and approvers (including an owner with approve permission) may approve/reject pending. `availableActions` contains `update,submit,delete,revoke,approve,reject` as applicable. Approval atomically freezes one official station under `CD-DEMO-[two-digit sequence]` in `inactive` and marks the source request `confirmed`. `active` is reserved for the downstream approved fuel/PO programs that are outside this module.

## iGAS and barem

| Method and path | Input | Data |
| --- | --- | --- |
| POST `S/sensors/igas/check` | `{vendor:"igas",sensorExternalId}`; `externalSensorKey` alias | `{vendor,sensorExternalId,code?,name?,isConnected,status,checkedAtUtc,lastReadingAtUtc,responseTimeMs,lastHeightCm,lastVolumeLiters,messageCode,message,isLinked}` |
| POST `S/barem/upload` | Multipart `file`, optional paired `sensorVendor,externalSensorKey` | Curve plus `fileDocumentId,originalFileName,contentType,size,uploadedAt,expiresAt,sourceContentHash` |
| POST `S/barem/preview` | `{fileAttachmentId,sensor?:{vendor,externalSensorKey}}` | Curve plus `fileAttachmentId,originalFileName,contentType,sourceContentHash` |
| GET `S/barem/template` | None | XLSX template |

Curve = `{conversionMethod:"piecewiseLinearInterpolation",conversionMethodVersion:1,pointCount,minHeightCm,maxHeightCm,minVolumeLiters,maxVolumeLiters,points:[{sortOrder,heightCm,volumeLiters}],currentVolume?}`. Current volume = `{vendor,externalSensorKey,checkedAtUtc,measuredAtUtc,currentHeightCm,currentVolumeLiters}`. Demo online readings are within a 0–100 cm template range. Upload accepts `.xlsx` only (10 MB), checks the first worksheet A/B headers within 20 rows and 10–5,000 numeric nonnegative rows with strictly increasing heights and nondecreasing volumes, and uses piecewise linear interpolation. Error metadata uses physical worksheet row numbers. Workbook bytes and parsed points are stored locally in MySQL. Unattached uploads expire after 24 hours; a document referenced by a saved request is retained. Check reports offline/no-reading/range outcomes via 200 `messageCode`; upload and preview return structured 4xx in these cases. Unlinked sensor checks can return `volumeSensorUnlinked`, with null liters until a barem is previewed or linked.

## Errors and compatibility

```json
{"isSuccess":false,"statusCode":400,"errorCode":"InternalFuelStationRequest.BaremValueNegative","errorType":"Validation","message":"A barem value is negative.","fieldErrors":{"baremFile":[{"code":"InternalFuelStationRequest.BaremValueNegative","message":"A barem value is negative.","metadata":{"rowNumber":7,"value":-120}}]}}
```

Use field-level `code` and metadata first, envelope `errorCode` second and English `message` as fallback. Multiple validation issues can use `Validation.Failed`. Business errors use the SRS names, including `IgasSensor.NotFound` (404), `IgasSensor.SensorExternalIdRequired`, `IgasSensor.VendorInvalid`, `InternalFuelStationRequest.SensorNotOnline`, `InternalFuelStationRequest.SensorReadingRequired`, `FuelTankBarem.HeightBelowRange/HeightAboveRange` (400), `AuthZ.PermissionMissing` (403), `Document.NotFound` (404), `Document.TemporaryFileExpired` (422), and `InternalFuelStationRequest.VersionConflict` / `InvalidTransition` / `SensorAlreadyLinked` (409). Unlike the ASP.NET edge cases, Orca maps bad JSON/parameters for this module into its error envelope. `barem/preview` has no `isValid` or `errors` success fields.

Orca shares the existing ERP read/create route groups and the documented iGAS/barem wire names, with simplified local workflow metadata and synchronous export. Approval workflow inbox notifications, historical ERP migration, live vendors, live HRM and downstream activation are outside the starter. The current local `transport-erp` checkout exposes the endpoint/DTO source but lacks the canonical Markdown path in its tracked files; the authenticated Confluence mirror supplies the error code contract. [Module](https://deltavn.atlassian.net/wiki/spaces/LG/pages/209715349) · [Lifecycle](https://deltavn.atlassian.net/wiki/spaces/LG/pages/252870657) · [List](https://deltavn.atlassian.net/wiki/spaces/LG/pages/249626625) · [Detail](https://deltavn.atlassian.net/wiki/spaces/LG/pages/249626634) · [Create](https://deltavn.atlassian.net/wiki/spaces/LG/pages/209846432) · [Barem/iGAS](https://deltavn.atlassian.net/wiki/spaces/LG/pages/314277938) · [Bulk actions](https://deltavn.atlassian.net/wiki/spaces/LG/pages/314409002)
