# Thanh toán trả sau backend handoff

Hợp đồng wire là [postpaid-payments-api.md](postpaid-payments-api.md). Mọi package bên dưới tương đối với `com.orca.backend.features.postpaid`. Tài liệu này ghi phần **Thanh toán** (BE-4, UC12.05.04, M11) và **đọc thông báo** (D15); các luồng khác ghi trong tài liệu và test của task sở hữu.

## Thanh toán và thông báo

| Route (`P` = `PostpaidApiContract.BASE`) | Controller | Service | Quyền |
| --- | --- | --- | --- |
| GET `P/periods/{periodId}/payment-summary?paymentId=` | `controller.PostpaidPaymentController` | `service.PostpaidPaymentService#summary` | pay |
| POST `P/periods/{periodId}/payments` | `controller.PostpaidPaymentController` | `service.PostpaidPaymentService#record` | pay |
| PUT `P/periods/{periodId}/payments/{paymentId}` | `controller.PostpaidPaymentController` | `service.PostpaidPaymentService#update` | pay |
| GET `P/notifications?unreadOnly=false` | `controller.PostpaidNotificationController` | `service.PostpaidNotificationService#inbox` (BE-0) | view |

Controller gắn `@PostpaidEndpoint`, đọc `X-Postpaid-Actor` với `required = false` và gọi `PostpaidActorResolver.resolve(header).requirePay()` hoặc `requireView()` trước khi vào service, nên thứ tự là module, actor/quyền, rồi guard của service. Lỗi parse body (JSON hỏng, thiếu `version`, `version` hoặc `amount` không phải số JSON) xảy ra khi Spring bind body, trước mọi bước, và trả `Validation.Failed`.

**Payload.** `PostpaidPaymentService.PaymentRequest(version, type, amount, paidAt)` là body của POST và PUT; `PaymentSummary` và `SummaryPayment` là data của `payment-summary`. Các record này lồng trong service (cùng kiểu với `PostpaidClosingController` của BE-3) vì BE-4 không sở hữu `dto/request`. `amount` là `BigDecimal` qua deserializer `JsonNumber`, chỉ nhận token số JSON nên giữ phần lẻ (`1.5` không bị làm tròn thành `1`, K7). `type` và `paidAt` nhận dạng chuỗi để lỗi của chúng là lỗi field ở bước 7. `paidAt` parse bằng `ISO_OFFSET_DATE_TIME` (nhận `Z`, `+00:00`, `+07:00`), cắt về micro giây theo `DATETIME(6)` rồi so với `PostpaidTime.now()`; thiếu offset trả `Validation.Failed` field `paidAt`.

**Thứ tự kiểm tra (K8).**

| Route | Sau quyền |
| --- | --- |
| Summary tạo mới, POST | Kỳ (`PeriodNotFound`) → kỳ chưa `settled` (`PeriodNotPayable`) → POST: `version` (`VersionConflict`) → `type`, `amount`, `paidAt` |
| Summary `?paymentId=`, PUT | Kỳ (`PeriodNotFound`) → lần thuộc kỳ (`PaymentNotFound`) → lần có `no` lớn nhất (`PaymentNotEditable`) → PUT: `version` → `type`, `amount`, `paidAt` |

Bước 7 gom lỗi `type`, `amount`, `paidAt` bằng `PostpaidException.fields`: một lỗi giữ mã riêng, nhiều lỗi thành `Validation.Failed`. `amount` chỉ kiểm khi `type=partial`, theo thứ tự thiếu (`AmountRequired`) → phần lẻ khác 0 hoặc `|amount| > 9007199254740991` (`AmountInvalid`) → `≤ 0` (`AmountNotPositive`) → lớn hơn số còn phải trả (`AmountExceedsRemaining`, metadata `remainingAmount`). `type` khác `partial`/`full` trả `Validation.Failed` field `type`. `full` bỏ qua `amount` client gửi.

**Transaction.** `record` và `update` chạy `@Transactional`: khoá dòng kỳ bằng `PostpaidLedgerService.lockPeriod` (thanh toán chỉ khoá kỳ; chốt khoá NCC rồi kỳ, nên không tạo vòng chờ), đọc ledger trong cùng transaction để có `paidAmount`, `paymentCount`, trạng thái, rồi:

1. Tính số còn phải trả: tạo mới là `totalAmount − paidAmount`; sửa là `totalAmount − (paidAmount − amount của lần đang sửa)`. `full` lưu đúng số này.
2. POST chèn lần mới với `no = paymentCount + 1`, `recordedBy/At`; PUT cập nhật `type`, `amount`, `paidAt`, `updatedBy/At` của lần mới nhất, giữ `no` và `recordedBy/At`.
3. `PostpaidPeriodRepository.bumpVersion(id, version)` tăng `version` của kỳ; không đổi `updatedBy/At` của kỳ (chỉ sửa chốt mới đổi).
4. `PostpaidActivityService.recordPayment` ghi đúng một mục `recordPayment` (`Đã ghi nhận thanh toán 25,000,000 đ — Lần 2`) hoặc `updatePayment` (`Đã cập nhật ghi nhận thanh toán lần 2`), `metadata.amount` là số đã lưu.
5. `PostpaidNotificationService.notify` ghi thông báo cho `closedBy` của kỳ, bỏ qua khi trùng người thực hiện, với câu D24/D25 (`… vừa được ghi nhận thanh toán kỳ DD/MM-DD/MM bởi fullName.` / `… vừa được cập nhật ghi nhận thanh toán kỳ …`).
6. `PostpaidLedgerService.mutation(periodId, actor, [period.month], message)` đọc lại `PeriodDetail`, `openPeriod`, `affectedMonths` (tháng của kỳ, trạng thái tính lại) và trả toast `Đã ghi nhận thanh toán thành công.` hoặc `Đã cập nhật ghi nhận thanh toán thành công.`.

Mọi lỗi ở bất kỳ bước nào rollback cả lần lưu, `version`, lịch sử và thông báo. Sửa lần mới nhất về `0` dừng ở bước 7 với `AmountNotPositive` nên kỳ, các lần, lịch sử và thông báo giữ nguyên (L4).

**Summary.** Đọc ledger không khoá. Tạo mới: `paidBeforeAmount = paidAmount`, `defaultPaidAt = now`, `payment = null`. Chỉnh sửa: `paidBeforeAmount = paidAmount − amount` của lần đang sửa, `remainingAmount = totalAmount − paidBeforeAmount`, `defaultPaidAt = paidAt` của lần đó, `payment = {id,no,type,amount,paidAt}`; áp dụng cả kỳ `settled`. `defaultType` luôn `partial`. `version` là `version` của kỳ để gửi lại khi lưu.

**Thông báo.** `GET P/notifications` trả `{items, unreadCount}` của actor hiện tại (`recipient_id`), `unreadOnly=true` chỉ lấy dòng chưa đọc, sắp `createdAt` rồi `id` giảm dần, tối đa `PostpaidNotificationService.PAGE_LIMIT = 100`. `unreadCount` đếm mọi dòng chưa đọc của actor, không phụ thuộc `unreadOnly` hay giới hạn 100. `unreadOnly` sai kiểu trả `Validation.Failed` field `unreadOnly`. Chưa có endpoint đánh dấu đã đọc (GĐ 14).

## Test

Chạy với JDK 27 (`JAVA_HOME`) từ gốc repo:

```powershell
.\mvnw.cmd "-Dtest=PostpaidPaymentApiTest,PostpaidNotificationApiTest" test
```

`PostpaidPaymentApiTest` (19 ca) và `PostpaidNotificationApiTest` (6 ca) dùng H2 riêng mỗi lớp qua `PostpaidTestDatabase`, đồng hồ `PostpaidTestClock` đứng yên ở `2026-04-15T03:00:00Z` và `POST P/demo/reset` trước mỗi ca. Kỳ seed được tìm theo Ngày kết thúc `T−n` của NCC 1. Ca rollback thay `PostpaidActivityService` bằng `@MockitoSpyBean` và ném lỗi sau khi đã lưu lần thanh toán.

| Checklist | Ca test |
| --- | --- |
| D1 | `createSummaryReturnsTotalsAndDefaults` |
| D2 | `partialAmountIsRequiredWholePositiveSafeAndWithinTheRemainingAmount`, `bindingProblemsAreValidationFailed` |
| D3 | `fullPaymentStoresTheRemainingAmountAndSettles` |
| D4 | `typeAndPaidAtAreRequiredAndPaidAtIsNotAfterTheBackendNow`, `paidAtTakesAnyOffsetAndIsReturnedInUtc` |
| D5, D6 | `partialPaymentOnUnpaidPeriodMakesItPartiallyPaid`, `overduePeriodStaysOverdueOnPartialAndSettlesOnFull`, `loweringTheLatestPaymentOfASettledPeriodRecomputesItsStatus` |
| D7 | `settledPeriodTakesNoNewPayment`, `guardsOfTheSummaryFollowTheCheckOrder` |
| D8 | `updateSummaryLeavesOutThePaymentBeingEdited`, `onlyTheLatestPaymentOfThePeriodIsEditable`, `raisingTheLatestPaymentToFullSettlesThePeriod`, `updateChecksTheRemainingAmountWithoutThePaymentBeingEdited`, `editingTheLatestPaymentToZeroIsRefusedAndChangesNothing` |
| D9 | `staleVersionIsAConflictAndCheckedBeforeTheFields`, `failureAfterSavingRollsTheWholeMutationBack` |
| E4 (phần thanh toán) | `everyRouteNeedsPayPermissionBeforeAnyOtherCheck` |
| E7 | `recordingAndEditingAPaymentNotifiesTheCloserOfThePeriod`, `noPaymentNotificationWhenTheCloserRecordsThePayment` |
| E8 | `seededInboxesAreReadNewestFirstAndOnlyTheActorsOwn`, `unreadOnlyReturnsUnreadItemsAndTheCountCoversTheWholeInbox`, `inboxIsCappedAtOneHundredNewestByTimeThenId`, `inboxRejectsUnknownActorsAndBadFlags` |

## INT-1 cần kiểm

- Chạy cả bộ `.\mvnw.cmd verify` khi BE-1…BE-4 đã xong; BE-4 chỉ chạy hai lớp test của mình trên checkout chung.
- Playwright `screens/payment-modal/output/logic/payments.api.spec.ts`, `flows/output/logic/activity-notifications.api.spec.ts` (E5–E8) và E4 của `flows/output/logic/permissions.api.spec.ts`: các ca đang `test.fixme`, QA cần bỏ `fixme` khi chạy trên stack nghiệm thu. Các spec này dùng `GET P/periods/{id}` và `activity-history` của BE-2, `closings` của BE-3 và `months/{m}/periods` của BE-1 để đọc lại kỳ, tháng và lịch sử.
- So `Mutation.affectedMonths` của thanh toán với `GET P/suppliers/{id}/months/{month}/periods` (BE-1 dùng cùng `PostpaidLedgerService.month`).
- `paidAt` có phần lẻ được trả với phần lẻ (ví dụ `…T02:56:30.500Z`); client so theo instant như hợp đồng.
- Kiểm trên MySQL thật (`ORCA_POSTPAID_TEST_MYSQL_URL`) khoá `SELECT … FOR UPDATE` của kỳ khi hai request thanh toán chạy song song: request sau phải nhận `VersionConflict` nếu gửi `version` cũ.
- Người nhận thông báo thanh toán là `closedBy` ban đầu của kỳ (GĐ 14, còn là giả định); sửa chốt không đổi `closedBy`.
- FE gửi `amount` dạng số JSON; chuỗi số như `"1000"` trả `Validation.Failed` (envelope không có field vì lỗi xảy ra lúc parse body).
