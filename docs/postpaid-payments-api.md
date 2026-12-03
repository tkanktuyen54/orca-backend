# Thanh toán trả sau API (Feature 12.05, luồng Mua dầu)

Hợp đồng API local của Orca cho UC12.05.01–04, luồng **Mua dầu**. Nguồn duy nhất: `orca-confluence/features/postpaid-payments/` gồm `README.md`, `screens.md` (11 màn) và `decisions.md` (20 quyết định), cùng các trang SRS đọc bằng Atlassian MCP ngày 2026-12-03: [256835699 · Lưu đồ trạng thái][c-lifecycle] v3, [256802920 · UC12.05.01][c-overview] v12, [257228832 · UC12.05.02][c-detail] v10, [257327114 · UC12.05.03][c-close] v7, [257294415 · UC12.05.04][c-payment] v4, [253067265 · Common Rules][c-common] v40 (SC-01, SC-02, SC-08, SC-10, 2.19). `Dn` trỏ tới quyết định số n trong `decisions.md`, `Mn` trỏ tới màn số n trong `screens.md`.

Mọi đường dẫn bên dưới tương đối với `/api/fuel-management/v1`. Ký hiệu `P` = `/postpaid-payments`. Pha này chỉ có tài liệu; chưa có code.

## Quy ước chung

- Envelope thành công `{"isSuccess":true,"data":...}`, HTTP 200 cho mọi thao tác thành công (giống `internal-fuel-stations`). Lỗi dùng envelope ở mục [Lỗi](#lỗi).
- ID là số nguyên dương JSON. Enum trạng thái và action dùng camelCase. Tiền là VND, số nguyên JSON (scale 0), ví dụ `25000000`.
- Ngày nghiệp vụ (`startDate`, `endDate`, `dueDate`, `today`, `invoiceDate`) là `yyyy-MM-dd` theo múi giờ nghiệp vụ `Asia/Ho_Chi_Minh`. Tháng là `yyyy-MM`. Thời điểm (`closedAt`, `paidAt`, `orderedAt`, `occurredAt`, `uploadedAt`, `createdAt`) là ISO 8601 UTC, ví dụ `2026-04-11T02:15:00Z`; FE đổi sang giờ địa phương để hiển thị `dd/mm/yyyy HH:mm` (D12).
- "Hôm nay" (`today`) và "bây giờ" (`now`) luôn lấy từ đồng hồ BE inject được (mục [Đồng hồ và cấu hình](#đồng-hồ-và-cấu-hình)), không lấy từ máy client. FE dùng `today`/`now` của `GET P/lookups` làm mặc định Ngày kết thúc và Thời gian thanh toán.
- Tham số `flow` (D1): `purchase` (mặc định khi bỏ trống). `external-supply` trả 400 `Postpaid.FlowNotSupported`; giá trị khác trả 400 `Postpaid.FlowInvalid`. Route theo `periodId`, `documentId` không nhận `flow` vì bản ghi đã mang `flow`.
- Chống xung đột: mỗi kỳ đã chốt có `version` (bắt đầu `1`, tăng khi sửa chốt, ghi nhận hoặc sửa thanh toán). Kỳ Chưa chốt dùng `version` của sổ công nợ NCC (`ledgerVersion`, tăng khi tạo hoặc sửa chốt). Mọi mutation bắt buộc gửi `version` vừa đọc; lệch trả 409 `Postpaid.VersionConflict`.
- Message lỗi và toast bằng tiếng Việt. Câu có trong SRS được chép nguyên văn; câu tự đặt ghi ở [Giả định](#giả-định).

## Danh tính và quyền

Header tuỳ chọn `X-Postpaid-Actor` trên mọi request (D6). UI truyền `?actor=` rồi FE đổi thành header. Thiếu header thì dùng `admin`; giá trị lạ trả 403 `AuthZ.PermissionMissing`. Header chỉ là chỗ thay cho danh tính ERP ở local; tắt module bằng `orca.postpaid.local-enabled=false` ở môi trường không có danh tính tin cậy (khi tắt, mọi route trả 404 `Postpaid.ModuleDisabled`). Dữ liệu thuộc một chi nhánh demo `DEMO`.

| Actor (`username`) | id | `fullName` | `postpaid.view` | `postpaid.close` | `postpaid.pay` |
| --- | --- | --- | --- | --- | --- |
| `admin` | 1 | Quản trị viên | ✓ | ✓ | ✓ |
| `closer` | 2 | Người chốt công nợ | ✓ | ✓ | |
| `payer` | 3 | Người ghi nhận thanh toán | ✓ | | ✓ |
| `viewer` | 4 | Người xem | ✓ | | |

`postpaid.close` gồm cả sửa chốt và upload/xoá bảng kê; `postpaid.pay` gồm cả sửa thanh toán; xuất báo cáo đi theo `postpaid.view` (D6). `ActorRef` = `{id,username,fullName}`; FE hiển thị "Người ghi nhận: `username` - `fullName`" như Figma (M7).

## Endpoint theo màn

| Màn (`screens.md`) | Endpoint |
| --- | --- |
| 1 · Tổng quan, chưa chọn NCC | `GET P/lookups`, `GET P/suppliers` |
| 2 · Tổng quan, NCC không cọc | `GET P/suppliers/{supplierId}/years`, `GET P/suppliers/{supplierId}/overview` (`summary`, `months`), `POST P/suppliers/{supplierId}/exports` |
| 3 · Tổng quan, NCC có cọc | `GET P/suppliers/{supplierId}/overview` (`deposit`, `months`), `GET P/suppliers/{supplierId}/years` |
| 4 · Bảng công nợ, tháng mở | `GET P/suppliers/{supplierId}/months/{month}/periods` |
| 5 · Kỳ Chưa chốt | `GET P/suppliers/{supplierId}/open-period` |
| 6–9 · Kỳ Chưa thanh toán, Thanh toán một phần, Quá hạn, Đã tất toán | `GET P/periods/{periodId}`, `GET P/periods/{periodId}/activity-history`, `GET P/documents/{documentId}/content` |
| 10 · Modal Chốt công nợ | Tạo mới: `GET P/suppliers/{supplierId}/closings/preview`, `POST P/suppliers/{supplierId}/closings`. Chỉnh sửa: `GET P/periods/{periodId}/closing/preview`, `PUT P/periods/{periodId}/closing`. Bảng kê: `POST P/documents`, `DELETE P/documents/{documentId}`, `GET P/documents/{documentId}/content` |
| 11 · Modal Ghi nhận thanh toán | `GET P/periods/{periodId}/payment-summary`, `POST P/periods/{periodId}/payments`, `PUT P/periods/{periodId}/payments/{paymentId}` |
| Ngoài màn (D15, seed) | `GET P/notifications`, `POST P/demo/reset` |

## Lookup

| Method và path | Quyền | Data |
| --- | --- | --- |
| GET `P/lookups?flow=purchase` | view | `{branchCode:"DEMO",flow,actor:ActorRef,permissions:{view,close,pay},today,now,dueSoonDays:7,depositThresholdPercent:95,upload:{allowedExtensions:["pdf","jpg","jpeg","png","xml"],maxFileSizeBytes:10485760}}` |
| GET `P/suppliers?flow=purchase&search=` | view | Mảng `SupplierRef`, sắp theo `name`. Chỉ NCC HHDV có phương thức trả sau và loại NCC = Mua dầu (UC12.05.01 mục 3.1). `search` tìm trong `code` và `name`, không phân biệt hoa thường và dấu; tối đa 50 dòng. |
| GET `P/suppliers/{supplierId}/years?flow=purchase` | view | `{years:[2026,2025],defaultYear:2026}`. Từ năm hiện tại lùi về năm có PO sớm nhất của NCC, giảm dần; NCC chưa có PO chỉ có năm hiện tại. `defaultYear` = năm hiện tại. |

`SupplierRef` = `{id,code,name,hasDeposit,depositAmount,paymentTermBasis,paymentTermDays}`. `depositAmount` là `null` khi `hasDeposit=false`. `paymentTermBasis` = `monthEnd | closingDate | invoiceDate` (D7).

Trước khi chọn NCC (M1), FE hiện dropdown năm với `today` của lookup và empty state; nút "Xuất báo cáo" chỉ bật khi đã chọn NCC.

## Tổng quan và tháng

| Method và path | Quyền | Data |
| --- | --- | --- |
| GET `P/suppliers/{supplierId}/overview?flow=purchase&year=2026` | view | `Overview` |
| GET `P/suppliers/{supplierId}/months/{month}/periods?flow=purchase` | view | `{month:MonthSummary,periods:[PeriodSummary]}` |
| POST `P/suppliers/{supplierId}/exports` | view | Body `{flow?,year}`. Tải về đồng bộ file `.xlsx` |

`year` mặc định là năm hiện tại; năm sau năm hiện tại trả 400 `Postpaid.YearInvalid`. Năm trước năm có PO đầu tiên vẫn trả 200, mọi tháng là `noTransaction`. `month` sai định dạng hoặc sau tháng hiện tại trả 400 `Postpaid.MonthInvalid`.

```text
Overview = {
  flow, year, today,
  supplier: SupplierRef,
  summary: {totalDebtAmount, paidAmount, remainingAmount},
  deposit: null | {depositAmount, usedAmount, remainingAmount, exceededAmount,
                   usedPercent, remainingPercent, exceededPercent,
                   thresholdPercent, level, overduePeriodCount},
  months: [MonthSummary]
}
MonthSummary = {month:"2026-04", year, monthNumber, status, totalAmount, periodCount, isCurrentMonth}
```

**Nhánh A, ba thẻ (D14).** `summary` chỉ cộng các kỳ **đã chốt** thuộc năm (năm của tháng kỳ, tháng kỳ = tháng của Ngày kết thúc, D8): `totalDebtAmount` = Σ tổng kỳ; `paidAmount` = Σ thanh toán của các kỳ đó; `remainingAmount` = hiệu. FE tô đỏ "Còn phải trả" khi > 0. Kỳ Chưa chốt tạm tính không được cộng.

**Nhánh B, thanh cọc (D2).** `deposit` khác `null` khi `supplier.hasDeposit=true`; FE dùng khối này **thay** ba thẻ (BE vẫn trả `summary` để export và test dùng chung). `usedAmount` ("Đã dùng") = Σ (tổng − đã trả) của mọi kỳ đã chốt chưa tất toán. `remainingAmount` = max(0, cọc − đã dùng), `exceededAmount` = max(0, đã dùng − cọc) (nhãn "Quá"). `usedPercent` = đã dùng / cọc × 100; `remainingPercent` = max(0, 100 − usedPercent); `exceededPercent` = max(0, usedPercent − 100); làm tròn HALF_UP về số nguyên. `level` tính trên tỉ lệ chưa làm tròn: `normal` khi < 95% (thanh xanh), `warning` khi ≥ 95% và chưa vượt cọc (thanh đỏ), `exceeded` khi đã dùng > cọc (thanh đỏ, hiện "Quá"). `thresholdPercent` = 95. `overduePeriodCount` = số kỳ đang `overdue`; FE hiện banner "Có [N] kỳ quá hạn thanh toán - cần xử lý ngay" khi > 0. Khối cọc và banner tính trên mọi năm, không lọc theo `year` (Giả định 4).

**Danh sách tháng (D3, D9, D10, D14).** `months` gồm tháng 12→1 của năm đã qua, hoặc tháng hiện tại→1 của năm hiện tại, sắp từ mới đến cũ. `totalAmount` = Σ tổng các kỳ thuộc tháng, **gồm** kỳ Chưa chốt tạm tính. `periodCount` đếm kỳ hiển thị trong tháng. `isCurrentMonth=true` cho tháng của `today`; FE mở sẵn tháng này, các tháng khác thu gọn (D9). `status` (D3):

| `status` | Nhãn | Điều kiện, xét theo thứ tự |
| --- | --- | --- |
| `noTransaction` | Không giao dịch | Tháng không có kỳ nào có PO (kỳ Chưa chốt không có PO không tính) |
| `overdue` | Quá hạn | Có ít nhất một kỳ `overdue` |
| `inProgress` | Đang diễn ra | Có ít nhất một kỳ `open` có PO, `unpaid` hoặc `partiallyPaid` |
| `completed` | Hoàn tất | Mọi kỳ có PO của tháng đều `settled` |

`periods` của tháng sắp theo `startDate` tăng dần, kỳ Chưa chốt luôn ở cuối (D10). Kỳ Chưa chốt chỉ nằm trong tháng hiện tại.

**Xuất báo cáo (D11, 2.19).** File `cong-no-tra-sau-<supplierCode>-<year>.xlsx`, một sheet "Công nợ trả sau". Đầu sheet: Nhà cung cấp, Luồng "Mua dầu", Năm, Thời điểm xuất, rồi ba số Nhánh A hoặc khối cọc Nhánh B (Tổng cọc, Đã dùng, Còn lại/Quá, %, Số kỳ quá hạn). Bảng: `Tháng | Trạng thái tháng | Kỳ | Trạng thái kỳ | Ngày chốt | Hạn thanh toán | Số PO | Tổng công nợ | Đã thanh toán | Còn lại`, theo đúng thứ tự `months` và `periods`; tháng không có kỳ ghi một dòng với cột kỳ là "—"; kỳ Chưa chốt ghi tổng kèm "(tạm tính)". Nhãn trạng thái dùng nhãn tiếng Việt ở bảng trên và bảng trạng thái kỳ.

## Kỳ chốt công nợ

| Method và path | Quyền | Data |
| --- | --- | --- |
| GET `P/suppliers/{supplierId}/open-period?flow=purchase` | view | `PeriodDetail` của kỳ Chưa chốt, hoặc `null` khi không có kỳ Chưa chốt |
| GET `P/periods/{periodId}` | view | `PeriodDetail` của kỳ đã chốt |
| GET `P/periods/{periodId}/activity-history` | view | Mảng `Activity`, mới nhất trước |

```text
PeriodSummary = {
  id,                // null với kỳ Chưa chốt
  supplierId, flow, month, status, isTentative,
  startDate, endDate,
  closedAt, closedBy,                 // null với kỳ Chưa chốt
  totalAmount, paidAmount, remainingAmount,
  dueDate, dueState, daysUntilDue,    // dueDate, daysUntilDue null với kỳ Chưa chốt
  purchaseOrderCount, documentCount, paymentCount,
  version, availableActions
}
PeriodDetail = PeriodSummary + {
  paymentTermBasis, paymentTermDays, invoiceDate,
  updatedAt, updatedBy,
  progress: null | {paidAmount, remainingAmount, paidPercent, remainingPercent, isOverdue},
  purchaseOrders: [PurchaseOrder],
  documents: [Document],
  payments: [Payment]
}
PurchaseOrder = {id, code, orderedAt, responsible:{employeeId, code, fullName, avatarUrl}, amount}
Document      = {id, fileName, contentType, size, uploadedAt, uploadedBy, downloadUrl}
Payment       = {id, no, type, amount, paidAt, recordedBy, recordedAt, updatedBy, updatedAt, availableActions}
Activity      = {id, action, content, actor, occurredAt, metadata:{startDate, endDate, paymentNo?, amount?}}
```

**Kỳ Chưa chốt (M5).** Không lưu bảng; BE dựng khi đọc. `startDate` = Ngày kết thúc của kỳ đã chốt mới nhất + 1, hoặc ngày đặt của PO chưa chốt sớm nhất khi NCC chưa có kỳ nào (D8). `endDate` = `today`. `purchaseOrders` = PO chưa chốt có ngày đặt (theo `Asia/Ho_Chi_Minh`) trong `[startDate, today]`. `totalAmount` = Σ giá trị PO, `isTentative=true`, `month` = tháng của `today`, `dueState=none`, `paidAmount=0`, `documents=[]`, `payments=[]`, `progress=null`, `version` = `ledgerVersion` của NCC. Không có kỳ Chưa chốt khi `startDate > today` hoặc NCC chưa có PO nào; khi đó route trả `null` và tháng không chứa kỳ này. Kỳ Chưa chốt có 0 PO vẫn hiện trong tháng hiện tại với tổng 0 và không có action.

**Kỳ đã chốt (M6–M9).** `closedAt` là thời điểm bấm Chốt (header "Chốt DD/MM/YYYY"); sửa chốt không đổi `closedAt` và `closedBy`, chỉ cập nhật `updatedAt`, `updatedBy`. `totalAmount` = Σ giá trị PO gán cho kỳ, lưu lại lúc chốt hoặc sửa chốt. `paidAmount` = Σ `payments.amount`; `remainingAmount` = `totalAmount` − `paidAmount`. `purchaseOrders` sắp theo `orderedAt` rồi `code` tăng dần; dòng PO không có link (D16). `payments` sắp theo `no` giảm dần ("Lần N" mới nhất trên cùng, M7). `documents` sắp theo `uploadedAt` tăng dần, `downloadUrl` = `P/documents/{id}/content`.

**Trạng thái kỳ (D4), tính khi đọc so với `today`.**

| `status` | Nhãn | Điều kiện, xét theo thứ tự |
| --- | --- | --- |
| `open` | Chưa chốt | Kỳ Chưa chốt dựng ở trên |
| `settled` | Đã tất toán | `paidAmount = totalAmount` |
| `overdue` | Quá hạn | `today > dueDate` (kể cả khi chưa trả đồng nào) |
| `partiallyPaid` | Thanh toán một phần | `paidAmount > 0` |
| `unpaid` | Chưa thanh toán | Còn lại |

**Hạn thanh toán (D7, UC12.05.03 dòng 5).** Lưu `dueDate` cùng `paymentTermBasis`, `paymentTermDays` chụp từ NCC lúc chốt; tính lại khi sửa chốt.

| `paymentTermBasis` | `dueDate` |
| --- | --- |
| `monthEnd` | Ngày cuối tháng của Ngày kết thúc + `paymentTermDays` |
| `closingDate` | Ngày kết thúc + `paymentTermDays` |
| `invoiceDate` | `invoiceDate` + `paymentTermDays`; chưa có hoá đơn thì dùng Ngày kết thúc. Demo không có hoá đơn nên `invoiceDate` luôn `null`. |

**`dueState` (D13).** `daysUntilDue` = `dueDate − today` (âm khi đã quá hạn). `none` với kỳ Chưa chốt; `normal` với kỳ `settled`; với kỳ còn lại `overdue` khi `today > dueDate`, `dueSoon` khi `0 ≤ daysUntilDue ≤ orca.postpaid.due-soon-days` (mặc định 7), ngược lại `normal`. FE: `dueSoon` → "Hạn: … - Sắp đến hạn" màu cam, `overdue` → "Hạn: … - quá hạn" màu đỏ, `none` → "Chưa có hạn thanh toán".

**Tiến độ.** `progress` khác `null` khi `status` là `partiallyPaid`, hoặc `overdue` với `paidAmount > 0` (UC12.05.02 mục 3.2). `paidPercent` = `paidAmount / totalAmount × 100` làm tròn HALF_UP về số nguyên, `remainingPercent` = 100 − `paidPercent`. `isOverdue=true` khi kỳ `overdue`; FE đổi nhãn bên phải thành "QUÁ HẠN" màu đỏ, số còn lại là số quá hạn.

**`availableActions` (D5).** BE tính theo actor; FE chỉ hiện nút có trong mảng.

| Action | Nhãn FE | Có khi |
| --- | --- | --- |
| `close` | Chốt công nợ | Kỳ `open` có ≥ 1 PO, actor có `postpaid.close` |
| `updateClosing` | Cập nhật CN | Kỳ đã chốt mới nhất của NCC (liền trước kỳ Chưa chốt), `paymentCount = 0`, actor có `postpaid.close`; áp dụng cả khi đã quá hạn (D8) |
| `recordPayment` | Ghi nhận TT | Kỳ đã chốt, `status ≠ settled`, actor có `postpaid.pay` |
| `updatePayment` | ✏️ trên dòng Lịch sử thanh toán mới nhất | Kỳ có ≥ 1 lần thanh toán, actor có `postpaid.pay`; mọi trạng thái đã chốt kể cả `settled`. `Payment.availableActions` chỉ chứa `updatePayment` ở lần có `no` lớn nhất |
| `viewActivity` | Lịch sử hoạt động | Mọi kỳ đã chốt, actor có `postpaid.view`. Kỳ Chưa chốt không có (Giả định 7) |

**Lịch sử hoạt động (D20, SC-08).** Mỗi mục có `action` = `close | updateClosing | recordPayment | updatePayment`, `actor` (ActorRef), `occurredAt` và `content` theo mẫu câu UC, ngày dạng `DD/MM`, số tiền dạng `25,000,000 đ`:

| `action` | `content` |
| --- | --- |
| `close` | `Đã chốt công nợ kỳ [DD/MM – DD/MM]` |
| `updateClosing` | `Đã cập nhật kỳ chốt công nợ kỳ [DD/MM – DD/MM]` (khoảng ngày sau khi sửa) |
| `recordPayment` | `Đã ghi nhận thanh toán [X đ] — Lần [N]` |
| `updatePayment` | `Đã cập nhật ghi nhận thanh toán lần [N]` |

`metadata` mang giá trị thô để FE tự định dạng nếu cần. Icon do FE chọn.

## Chốt công nợ (M10, UC12.05.03)

| Method và path | Quyền | Body / query | Data |
| --- | --- | --- | --- |
| GET `P/suppliers/{supplierId}/closings/preview?flow=purchase&endDate=` | close | `endDate` mặc định `today` | `ClosingPreview` (`mode:"create"`) |
| POST `P/suppliers/{supplierId}/closings?flow=purchase` | close | `{version,endDate,documentIds?:number[]}` | `Mutation` |
| GET `P/periods/{periodId}/closing/preview?endDate=` | close | `endDate` mặc định Ngày kết thúc hiện tại của kỳ | `ClosingPreview` (`mode:"update"`) |
| PUT `P/periods/{periodId}/closing` | close | `{version,endDate,documentIds:number[]}` | `Mutation` |

```text
ClosingPreview = {
  mode, periodId, supplierId, flow, version,
  startDate, endDate, minEndDate, maxEndDate,
  paymentTermBasis, paymentTermDays, invoiceDate, dueDate,
  purchaseOrders: [PurchaseOrder], purchaseOrderCount, totalAmount,
  documents: [Document]          // mode "update": bảng kê đang gắn với kỳ
}
Mutation = {period: PeriodDetail, openPeriod: PeriodSummary | null, affectedMonths: [MonthSummary], message}
```

Preview không ghi gì; FE gọi lại mỗi khi đổi Ngày kết thúc để tải lại PO, tổng và hạn (UC12.05.03 bước 4). `version` trong preview là giá trị cần gửi lại khi lưu.

**Quy tắc ngày (D8).**

- `startDate` chỉ đọc, BE tự tính, client không gửi. Tạo mới: bằng `startDate` của kỳ Chưa chốt. Chỉnh sửa: giữ nguyên `startDate` của kỳ.
- `minEndDate` = `startDate`, `maxEndDate` = `today`. Ràng buộc `startDate ≤ endDate ≤ today`.
- Kỳ thuộc tháng của `endDate`; sửa chốt có thể chuyển kỳ sang tháng khác, `affectedMonths` liệt kê mọi tháng bị đổi.
- PO của kỳ: tạo mới lấy PO chưa chốt có ngày đặt trong `[startDate, endDate]`. Chỉnh sửa lấy PO đang gắn với kỳ cộng PO chưa chốt, có ngày đặt trong `[startDate, endDate]`; kéo dài kỳ lấy thêm PO từ kỳ Chưa chốt, rút ngắn kỳ thì PO sau `endDate` trả về kỳ Chưa chốt, và kỳ Chưa chốt bắt đầu từ `endDate + 1`.
- Kỳ phải có ít nhất một PO.
- Chỉ sửa chốt khi kỳ là kỳ đã chốt mới nhất của NCC và chưa có lần thanh toán nào, kể cả khi đã quá hạn; ngược lại 409 `Postpaid.PeriodNotEditable`. Tạo mới khi không còn kỳ Chưa chốt có PO trả 409 `Postpaid.NothingToClose`.
- Kỳ đã chốt không có xoá hay thu hồi (Lưu đồ trạng thái).

**Khi lưu.** Service khoá dòng NCC (và kỳ khi sửa), so `version`, kiểm tra lại các quy tắc trên, gán PO, tính `totalAmount` và `dueDate`, gắn `documentIds`, rồi tăng `ledgerVersion` của NCC (và `version` của kỳ khi sửa) trong cùng transaction. Tạo mới sinh kỳ `version=1`, trạng thái tính ra là `unpaid` (hoặc `overdue` nếu hạn đã qua, ví dụ chốt muộn với `endDate` cũ). Ghi lịch sử `close` hoặc `updateClosing` và thông báo (mục [Thông báo](#thông-báo-in-app)). `message` (toast SC-01): "Đã chốt công nợ thành công." hoặc "Đã cập nhật kỳ chốt công nợ thành công.".

**Bảng kê (D11, SC-10).** `documentIds` của PUT là **toàn bộ** danh sách sau khi sửa: ID bỏ đi được gỡ và xoá khi lưu, nên bấm Huỷ không làm mất file đã gắn. Mỗi ID mới phải là file tạm do chính actor upload, chưa gắn kỳ nào và chưa hết hạn. Tối đa 20 file mỗi kỳ.

## Bảng kê

| Method và path | Quyền | Input | Data |
| --- | --- | --- | --- |
| POST `P/documents` | close | Multipart `file`, một file mỗi request; FE gọi nhiều lần cho nhiều file | `Document` (file tạm) |
| DELETE `P/documents/{documentId}` | close | — | `{id}`. Chỉ xoá file tạm của chính actor; file đã gắn kỳ trả 409 `Postpaid.DocumentAlreadyAttached` (gỡ bằng PUT closing) |
| GET `P/documents/{documentId}/content` | view | — | Nội dung file, `Content-Type` gốc, `Content-Disposition: attachment` với tên file gốc. File tạm chỉ chủ upload tải được |

Nhận phần mở rộng `pdf`, `jpg`, `jpeg`, `png`, `xml` và kiểm tra cả content type khai báo; mỗi file ≤ 10 MB (10,485,760 byte). File rỗng trả `Postpaid.FileRequired`. File tạm hết hạn sau 24 giờ nếu chưa gắn kỳ. Nội dung lưu trong MySQL như `fuel_station_document`.

## Thanh toán (M11, UC12.05.04)

| Method và path | Quyền | Body / query | Data |
| --- | --- | --- | --- |
| GET `P/periods/{periodId}/payment-summary?paymentId=` | pay | Không có `paymentId` = chế độ Tạo mới; có = Chỉnh sửa lần đó | `PaymentSummary` |
| POST `P/periods/{periodId}/payments` | pay | `{version,type,amount?,paidAt}` | `Mutation` |
| PUT `P/periods/{periodId}/payments/{paymentId}` | pay | `{version,type,amount?,paidAt}` | `Mutation` |

```text
PaymentSummary = {
  mode: "create" | "update", periodId, version, startDate, endDate,
  totalAmount, paidBeforeAmount, remainingAmount,
  defaultType: "partial", defaultPaidAt,
  payment: null | {id, no, type, amount, paidAt}
}
```

- `paidBeforeAmount` ("Đã thanh toán trước") = Σ các lần thanh toán, trừ lần đang sửa ở chế độ Chỉnh sửa. `remainingAmount` ("Còn phải thanh toán", D12) = `totalAmount − paidBeforeAmount`.
- `defaultType` = `partial` ("Thanh toán từng phần", D12). `defaultPaidAt` = `now` ở Tạo mới, `paidAt` của lần đang sửa ở Chỉnh sửa.
- `type` = `partial | full`. `partial` bắt buộc `amount`, `0 < amount ≤ remainingAmount`, số nguyên VND. `full` bỏ qua `amount` client gửi và lưu `amount = remainingAmount` tính trong transaction.
- `paidAt` là DateTime ISO 8601 có offset, bắt buộc, không được sau `now`.
- Tạo mới chỉ khi kỳ đã chốt và `status ≠ settled`; ngược lại 409 `Postpaid.PeriodNotPayable`. Lần mới có `no` = số lần hiện có + 1.
- Chỉnh sửa chỉ cho lần có `no` lớn nhất, ở mọi trạng thái đã chốt kể cả `settled`; lần khác trả 409 `Postpaid.PaymentNotEditable`. Không có xoá lần thanh toán.
- Service khoá kỳ, so `version`, lưu, tăng `version`. Trạng thái kỳ và tháng không lưu mà tính lại khi đọc theo D4 (bảng trạng thái kỳ ở trên): tất toán → `settled`; quá hạn → `overdue`; tổng > 0 → `partiallyPaid`; còn lại `unpaid`. Tháng tính lại theo bảng trạng thái tháng. `Mutation.affectedMonths` chứa tháng của kỳ.
- Ghi lịch sử `recordPayment` hoặc `updatePayment` và thông báo. `message`: "Đã ghi nhận thanh toán thành công." hoặc "Đã cập nhật ghi nhận thanh toán thành công.".

## Thông báo in-app

Ghi bảng `postpaid_notification` trong cùng transaction với mutation (D15); chưa có panel 🔔. Không dùng mã "N5".

| Method và path | Quyền | Data |
| --- | --- | --- |
| GET `P/notifications?unreadOnly=false` | view | `{items:[Notification],unreadCount}` của actor hiện tại, mới nhất trước, tối đa 100 |

`Notification` = `{id,action,module:"Cây dầu",feature:"Thanh toán trả sau",content,supplierId,periodId,actor,isRead,createdAt}`. Tiêu đề hiển thị theo SRS là "Cây dầu . Thanh toán trả sau". `[người thực hiện]` là `fullName`.

| `action` | Người nhận | `content` |
| --- | --- | --- |
| `close` | Actor có `postpaid.pay`, trừ người thực hiện | `Nhà cung cấp [Tên] vừa được chốt công nợ kỳ [DD/MM-DD/MM] bởi [người thực hiện] và đang chờ thanh toán.` |
| `updateClosing` | Như `close` | `Nhà cung cấp [Tên] vừa được cập nhật công nợ kỳ [DD/MM-DD/MM] bởi [người thực hiện] và đang chờ thanh toán.` |
| `recordPayment` | `closedBy` của kỳ, trừ khi trùng người thực hiện | `Nhà cung cấp [Tên] vừa được ghi nhận thanh toán kỳ [DD/MM-DD/MM] bởi [người thực hiện].` |
| `updatePayment` | Như `recordPayment` | `Nhà cung cấp [Tên] vừa được cập nhật ghi nhận thanh toán kỳ [DD/MM-DD/MM] bởi [người thực hiện].` |

## Seed demo và reset

`PostpaidDemoSeeder` nạp dữ liệu khi bảng `postpaid_supplier` rỗng lúc khởi động (`orca.postpaid.demo.seed-enabled`, mặc định `true`). Ngày tính tương đối so với `T` = `today` của đồng hồ lúc seed, nên luôn đủ trạng thái; muốn cố định lịch thì đặt `orca.postpaid.clock.fixed-instant`. Seed nằm sau seam repository (D7), không nối ERP.

| id | code | Tên | Loại / phương thức | Cọc | `paymentTermBasis` / ngày | Dữ liệu |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `NCC-TS-01` | Petrolimex Cầu Giấy | Mua dầu / trả sau | Không | `closingDate` / 15 | Đủ vòng đời (bảng dưới) |
| 2 | `NCC-TS-02` | PV Oil Hà Nội | Mua dầu / trả sau | 100,000,000 | `monthEnd` / 10 | Vượt cọc, 2 kỳ quá hạn |
| 3 | `NCC-TS-03` | Xăng dầu Long Biên | Mua dầu / trả sau | 200,000,000 | `invoiceDate` / 7 | Dưới ngưỡng 95%, không quá hạn |
| 4 | `NCC-TS-04` | Xăng dầu Mipec | Mua dầu / trả sau | Không | `closingDate` / 30 | Không có PO (mọi tháng `noTransaction`, không có kỳ Chưa chốt) |
| 5 | `NCC-TS-05` | Cấp dầu Sóc Sơn | Cấp dầu / trả sau | — | — | Không xuất hiện ở `flow=purchase` |
| 6 | `NCC-TS-06` | Petrolimex Trả trước | Mua dầu / trả trước | — | — | Không xuất hiện (không phải trả sau) |

Kỳ của NCC 1 (mỗi kỳ 2–8 PO, PO `PO-DM-xxxx` gán ba người phụ trách demo):

| Kỳ | Ngày kết thúc | Tổng | Thanh toán | Trạng thái kỳ / `dueState` | Ghi chú |
| --- | --- | --- | --- | --- | --- |
| 1 | T−400 | 40,000,000 | 2 lần, đủ | `settled` / `normal` | Năm trước, để `years` có ≥ 2 năm |
| 2 | T−70 | 30,000,000 | 1 lần `full` | `settled` / `normal` | |
| 3 | T−45 | 25,000,000 | Không | `overdue` / `overdue` | Quá hạn khi chưa trả đồng nào (D4) |
| 4 | T−30 | 50,000,000 | 1 lần 20,000,000 | `overdue` / `overdue` | Có `progress` với `isOverdue=true` |
| 5 | T−12 | 50,000,000 | 2 lần, tổng 25,000,000 | `partiallyPaid` / `dueSoon` | Hạn T+3 |
| 6 | T−3 | 25,000,000 | Không | `unpaid` / `normal` | Hạn T+12, có `updateClosing`, 2 bảng kê PDF |
| Chưa chốt | T | 3 PO | — | `open` / `none` | PO ở T−2, T−1, T |

NCC 2: kỳ T−95 `settled` (60,000,000); kỳ T−50 `overdue` (70,000,000, đã trả 20,000,000); kỳ T−45 `overdue` chưa trả (55,000,000, mới nhất nên có `updateClosing` dù quá hạn); kỳ Chưa chốt 4 PO trong T−20…T. Đã dùng 105,000,000 → `usedPercent` 105, `level=exceeded`, `exceededAmount` 5,000,000, `overduePeriodCount` 2. NCC 3: kỳ T−30 `settled` (40,000,000); kỳ T−5 `unpaid` (50,000,000, hạn T+2, `dueSoon`); kỳ Chưa chốt 2 PO. Đã dùng 50,000,000 → 25%, `level=normal`. Lần chốt seed do `closer` thực hiện, lần thanh toán seed do `payer`. Bảng thông báo và lịch sử seed khởi tạo khớp các lần chốt và thanh toán trên, thông báo đánh dấu đã đọc.

| Method và path | Quyền | Data |
| --- | --- | --- |
| POST `P/demo/reset` | Đủ cả ba quyền (`admin`) | `{seededAt,today}`. Xoá dữ liệu mọi bảng `postpaid_*` rồi seed lại theo đồng hồ hiện tại. Chỉ bật khi `orca.postpaid.demo.reset-enabled=true` (mặc định `true` ở local); tắt thì 404 `Postpaid.ModuleDisabled` |

## Đồng hồ và cấu hình

| Khoá | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `orca.postpaid.local-enabled` | `true` | Bật module local (header actor demo) |
| `orca.postpaid.zone` | `Asia/Ho_Chi_Minh` | Múi giờ tính ngày nghiệp vụ |
| `orca.postpaid.clock.fixed-instant` | (trống) | ISO instant, ví dụ `2026-04-15T03:00:00Z`; khi có thì đồng hồ đứng yên tại đó (e2e) |
| `orca.postpaid.due-soon-days` | `7` | Ngưỡng `dueSoon` (D13) |
| `orca.postpaid.deposit-threshold-percent` | `95` | Ngưỡng đỏ của thanh cọc (D2) |
| `orca.postpaid.demo.seed-enabled` | `true` | Seed khi bảng rỗng |
| `orca.postpaid.demo.reset-enabled` | `true` | Bật `POST P/demo/reset` |

Bean `Clock postpaidClock` (system clock theo `zone`, hoặc `Clock.fixed` khi có `fixed-instant`) được bọc bởi `PostpaidTime` với `now()`, `today()`, `zone()`. Mọi service nhận `PostpaidTime` qua constructor, không gọi `Instant.now()` hay `LocalDate.now()` trực tiếp. Test thay `postpaidClock` bằng `@TestConfiguration` + `@Primary` `Clock.fixed(...)` để kiểm tra chuyển `unpaid → overdue`, `dueSoon` và biên ngày hạn.

## Lỗi

```json
{"isSuccess":false,"statusCode":400,"errorCode":"Postpaid.EndDateBeforeStartDate","errorType":"Validation","message":"Ngày kết thúc không được trước ngày bắt đầu.","fieldErrors":{"endDate":[{"code":"Postpaid.EndDateBeforeStartDate","message":"Ngày kết thúc không được trước ngày bắt đầu.","metadata":{"startDate":"2026-04-11"}}]}}
```

FE ưu tiên `fieldErrors[*].code` và `metadata` để hiện lỗi inline, sau đó `errorCode`, cuối cùng `message`. Nhiều lỗi field cùng lúc dùng `errorCode` = `Validation.Failed`. JSON hỏng, sai kiểu tham số hoặc thiếu part trả 400 `Validation.Failed` trong cùng envelope. Lỗi không lường trước trả 500 `Postpaid.Unexpected` với message toast lỗi SC-01 "Đã xảy ra lỗi. Vui lòng thử lại.". `errorType` = `Validation | Forbidden | NotFound | Conflict | Unexpected`.

| `errorCode` | HTTP | Field | Message | Nguồn |
| --- | --- | --- | --- | --- |
| `Postpaid.FlowNotSupported` | 400 | `flow` | Luồng Cấp dầu mua ngoài chưa được hỗ trợ. | D1 · message tự đặt |
| `Postpaid.FlowInvalid` | 400 | `flow` | Luồng thanh toán không hợp lệ. | Tự đặt |
| `Postpaid.YearInvalid` | 400 | `year` | Năm không hợp lệ. | Tự đặt |
| `Postpaid.MonthInvalid` | 400 | `month` | Tháng không hợp lệ. | Tự đặt |
| `Postpaid.EndDateRequired` | 400 | `endDate` | Vui lòng chọn ngày kết thúc. | UC12.05.03 dòng 4 |
| `Postpaid.EndDateBeforeStartDate` | 400 | `endDate` | Ngày kết thúc không được trước ngày bắt đầu. | UC12.05.03 dòng 4 |
| `Postpaid.EndDateAfterToday` | 400 | `endDate` | Ngày kết thúc không được sau ngày hiện tại. | D8 · message tự đặt |
| `Postpaid.NoPurchaseOrders` | 400 | `endDate` | Không có đơn mua hàng nào trong kỳ chốt. | Tự đặt |
| `Postpaid.TooManyDocuments` | 400 | `documentIds` | Mỗi kỳ chốt tối đa 20 bảng kê. | Tự đặt |
| `Postpaid.PaymentTypeRequired` | 400 | `type` | Vui lòng chọn loại thanh toán. | Tự đặt |
| `Postpaid.AmountRequired` | 400 | `amount` | Vui lòng nhập số tiền. | UC12.05.04 |
| `Postpaid.AmountNotPositive` | 400 | `amount` | Số tiền thanh toán phải lớn hơn 0. | UC12.05.04 "chỉ nhập số dương" · message tự đặt |
| `Postpaid.AmountInvalid` | 400 | `amount` | Số tiền thanh toán không hợp lệ. | Số lẻ hoặc quá lớn · tự đặt |
| `Postpaid.AmountExceedsRemaining` | 400 | `amount` | Số tiền không được vượt quá số tiền còn phải trả. | UC12.05.04 |
| `Postpaid.PaidAtRequired` | 400 | `paidAt` | Vui lòng chọn thời gian thanh toán. | UC12.05.04 |
| `Postpaid.PaidAtInFuture` | 400 | `paidAt` | Thời gian thanh toán không được sau thời điểm hiện tại. | Tự đặt |
| `Postpaid.FileRequired` | 400 | `file` | Vui lòng chọn file tải lên. | Tự đặt |
| `Postpaid.FileTypeNotAllowed` | 400 | `file` | File upload lên không đúng định dạng. | SC-10 |
| `Postpaid.FileTooLarge` | 413 | `file` | Dung lượng các file tải lên không quá 10MB. | SC-10, giới hạn theo D11 |
| `Postpaid.DocumentExpired` | 422 | `documentIds` | File tải lên đã hết hạn. Vui lòng tải lại. | Tự đặt |
| `AuthZ.PermissionMissing` | 403 | — | Bạn không có quyền thực hiện thao tác này. | Mã dùng chung với fuel · message tự đặt |
| `Postpaid.ModuleDisabled` | 404 | — | Chức năng thanh toán trả sau đang tắt. | Tự đặt |
| `Postpaid.SupplierNotFound` | 404 | — | Không tìm thấy nhà cung cấp. | Tự đặt |
| `Postpaid.PeriodNotFound` | 404 | — | Không tìm thấy kỳ chốt công nợ. | Tự đặt |
| `Postpaid.PaymentNotFound` | 404 | — | Không tìm thấy lần thanh toán. | Tự đặt |
| `Postpaid.DocumentNotFound` | 404 | `documentIds` khi gắn | Không tìm thấy file. | Tự đặt |
| `Postpaid.VersionConflict` | 409 | — | Dữ liệu đã được người khác cập nhật. Vui lòng tải lại. | Tự đặt |
| `Postpaid.NothingToClose` | 409 | — | Không có đơn mua hàng nào chưa chốt công nợ. | Tự đặt |
| `Postpaid.PeriodNotEditable` | 409 | — | Chỉ được chỉnh sửa kỳ chốt liền trước kỳ chưa chốt và chưa có lần thanh toán nào. | Lưu đồ, UC12.05.03 · message tự đặt |
| `Postpaid.PeriodNotPayable` | 409 | — | Kỳ chốt công nợ đã tất toán, không thể ghi nhận thêm thanh toán. | UC12.05.04 điều kiện trước · message tự đặt |
| `Postpaid.PaymentNotEditable` | 409 | — | Chỉ được chỉnh sửa lần thanh toán mới nhất. | Lưu đồ · message tự đặt |
| `Postpaid.DocumentAlreadyAttached` | 409 | `documentIds` khi gắn | File đã được gắn với kỳ chốt khác. | Tự đặt |
| `Postpaid.Unexpected` | 500 | — | Đã xảy ra lỗi. Vui lòng thử lại. | SC-01 |

Lỗi field có `metadata`: `EndDate*` gửi `{startDate,maxEndDate}`; `AmountExceedsRemaining` gửi `{remainingAmount}`; lỗi tài liệu gửi `{documentId}` hoặc `{maxFileSizeBytes,allowedExtensions}`.

## Phản ánh quyết định

| D | Chỗ trong hợp đồng |
| --- | --- |
| 1 | Tham số `flow`, `Postpaid.FlowNotSupported`; sidebar chỉ bật Mua dầu là việc của FE |
| 2 | `Overview.deposit` (`usedAmount`, `level`, ngưỡng 95%, `exceededAmount`, `overduePeriodCount`), cọc lấy từ seed NCC |
| 3 | `MonthSummary.status` bốn giá trị, thứ tự ưu tiên |
| 4 | Bảng trạng thái kỳ tính khi đọc, `PostpaidTime` inject được |
| 5 | `availableActions` trên kỳ và trên lần thanh toán mới nhất |
| 6 | Bảng actor và quyền, header `X-Postpaid-Actor` |
| 7 | `paymentTermBasis`, `paymentTermDays`, bảng tính `dueDate`, seed sau seam repository |
| 8 | Quy tắc ngày ở mục Chốt công nợ, `PeriodNotEditable` |
| 9 | `MonthSummary.isCurrentMonth`; mở sẵn và thu gọn là FE |
| 10 | Thứ tự `months` và `periods` |
| 11 | `POST …/exports` `.xlsx`; upload PDF/JPG/PNG/XML, nhiều file, ≤ 10 MB |
| 12 | `defaultType=partial`, `paidAt` DateTime, `defaultPaidAt`; định dạng hiển thị và nhãn "Còn phải thanh toán" là FE |
| 13 | `dueState`, `daysUntilDue`, `orca.postpaid.due-soon-days` |
| 14 | `summary` chỉ cộng kỳ đã chốt; `MonthSummary.totalAmount` gồm kỳ tạm tính; năm lọc theo tháng kỳ |
| 15 | Bảng `postpaid_notification`, `GET P/notifications`, mẫu câu và người nhận |
| 16 | `PurchaseOrder` không có link chi tiết; không điều hướng là FE |
| 17 | Chỉ FE (BE đã có dữ liệu cho modal chế độ Chỉnh sửa, lỗi inline, lịch sử hoạt động, thanh cọc dưới ngưỡng) |
| 18 | Chỉ FE |
| 19 | Mọi công thức tính ở BE theo SRS; seed không chép số Figma |
| 20 | `Activity.action` bốn giá trị và mẫu `content` |

## Ownership (pha Implement)

Pha Implement giao **một task BE**. Mọi đường dẫn tương đối với `com.orca.backend.features.postpaid` (`src/main/java/com/orca/backend/features/postpaid/`), test ở `src/test/java/com/orca/backend/features/postpaid/`. Layout và cách đặt tên theo `docs/internal-fuel-stations-be-handoff.md`: `Controller`, `Service`, `Repository` (JDBC `JdbcClient`), record `Request`/`Response`/`Dto`, `Policy`, `Calculator`, `Exporter`, `Seeder`.

**File shared, làm trước và chỉ một nơi sửa.**

| File | Nội dung |
| --- | --- |
| `src/main/resources/db/migration/V3__create_postpaid_payments.sql` | `postpaid_supplier` (loại, phương thức, cọc, `payment_term_basis`, `payment_term_days`, `ledger_version`), `postpaid_employee`, `postpaid_purchase_order` (`period_id` nullable), `postpaid_period` (`start_date`, `end_date`, `period_month`, `total_amount`, `due_date`, basis/days chụp lại, `invoice_date`, `closed_by`, `closed_at`, `updated_by`, `updated_at`, `version`), `postpaid_payment` (`payment_no` duy nhất theo kỳ), `postpaid_document`, `postpaid_activity`, `postpaid_notification`. SQL phải chạy được trên MySQL và H2 `MODE=MySQL` của test |
| `src/main/resources/application.yml` | Khối `orca.postpaid.*` ở mục cấu hình. Giữ `spring.servlet.multipart.max-file-size: 10MB` |
| `PostpaidApiContract` | `BASE`, `ACTOR_HEADER = "X-Postpaid-Actor"`, hằng route, `documentUrl(id)` |
| `controller.PostpaidEndpoint`, `controller.PostpaidResponseFactory` | Annotation `@RestController` + `@ConditionalOnProperty(orca.postpaid.local-enabled)` để scope advice; `success(data)`, `workbook(name, bytes)`, `file(...)` |
| `exception.PostpaidException`, `exception.PostpaidExceptionHandler` | Envelope lỗi, các mã ở mục Lỗi, map `MaxUploadSizeExceededException` → `Postpaid.FileTooLarge` |
| `service.PostpaidActorResolver` | Bốn actor, `requireView/Close/Pay`, `findActor(key)` |
| `service.PostpaidTime`, `PostpaidClockConfig` | Bean `postpaidClock`, `now()`, `today()` |
| `service.PostpaidPeriodPolicy` | Trạng thái kỳ, `dueState`, trạng thái tháng, `progress`, `availableActions` kỳ và lần thanh toán. Hàm tĩnh, không I/O, test đơn vị riêng |
| `service.PostpaidDueDateCalculator` | Ba kiểu `paymentTermBasis` |
| `service.PostpaidLedgerService` | Dựng danh sách kỳ của NCC (kỳ đã chốt + kỳ Chưa chốt ảo) từ repository; mọi luồng đọc dùng chung |
| `service.PostpaidDemoSeeder` | Seed và reset ở mục Seed |
| `repository.*` | `PostpaidSupplierRepository` (`lockById`, `bumpLedgerVersion`), `PostpaidPurchaseOrderRepository`, `PostpaidPeriodRepository` (`lockById`, `update(id, expectedVersion, …)`), `PostpaidPaymentRepository`, `PostpaidDocumentRepository`, `PostpaidActivityRepository`, `PostpaidNotificationRepository` |

**Chia theo luồng, làm theo thứ tự, mỗi luồng có test API riêng.**

| Luồng | Controller | Service | Route | Test |
| --- | --- | --- | --- | --- |
| Lookup và Tổng quan | `PostpaidLookupController`, `PostpaidOverviewController` | `PostpaidLookupService`, `PostpaidOverviewService`, `PostpaidWorkbookExporter` | lookups, suppliers, years, overview, months/{month}/periods, exports | `PostpaidOverviewApiTest` |
| Kỳ | `PostpaidPeriodController` | `PostpaidPeriodService`, `PostpaidActivityService` | open-period, periods/{id}, activity-history | `PostpaidPeriodApiTest`, `PostpaidPeriodPolicyTest` |
| Chốt công nợ | `PostpaidClosingController`, `PostpaidDocumentController` | `PostpaidClosingService`, `PostpaidDocumentService` | closings/preview, closings, closing/preview, closing, documents | `PostpaidClosingApiTest` |
| Thanh toán | `PostpaidPaymentController` | `PostpaidPaymentService` | payment-summary, payments | `PostpaidPaymentApiTest` |
| Thông báo và demo | `PostpaidNotificationController`, `PostpaidDemoController` | `PostpaidNotificationService`, `PostpaidDemoSeeder` | notifications, demo/reset | Gộp vào test Chốt và Thanh toán |

Mutation service sở hữu `@Transactional`: khoá NCC hoặc kỳ trước khi kiểm tra, kiểm tra kết quả update có điều kiện theo `version`, ghi lịch sử và thông báo trong cùng transaction. Không sửa package `fuelstation`, `task` hay `config`. Khi xong, cập nhật `README.md` (layout) và thêm `docs/postpaid-payments-be-handoff.md` nếu task Implement yêu cầu.

## Giả định

Các điểm dưới đây chưa có trong SRS hoặc `decisions.md`; pha Acceptance kiểm theo đúng các giả định này trừ khi có quyết định mới.

1. Base `/api/fuel-management/v1/postpaid-payments` và package `com.orca.backend.features.postpaid` giữ như đầu bài. Header actor tên riêng `X-Postpaid-Actor` (D6), không dùng chung `X-Fuel-Actor`. Thiếu header thì là `admin`, giống fuel.
2. Mọi thành công trả 200; tiền là số nguyên VND, số lẻ trả `Postpaid.AmountInvalid`. Ngày nghiệp vụ tính theo `Asia/Ho_Chi_Minh`; PO thuộc ngày theo giờ đặt hàng ở múi giờ này.
3. `ActorRef` có `username` và `fullName`; Figma "TinPB2 - Phan Bảo Tín" ứng với `username - fullName`.
4. Khối cọc và số kỳ quá hạn của Nhánh B tính trên mọi kỳ của NCC, không lọc theo năm, vì cọc là hạn mức hiện tại của hợp đồng. Ba thẻ Nhánh A vẫn lọc theo năm (D14).
5. Phần trăm làm tròn HALF_UP về số nguyên; `level` và ngưỡng 95% xét trên giá trị chưa làm tròn. `warning` là ≥ 95% và chưa vượt cọc, `exceeded` là vượt cọc.
6. Kỳ Chưa chốt không lưu bảng; `version` của nó là `ledgerVersion` của NCC. Kỳ chỉ có trong tháng hiện tại; không có kỳ khi `startDate > today` hoặc NCC chưa có PO. Kỳ Chưa chốt 0 PO vẫn hiện, không có action, không làm tháng thành `inProgress`.
7. Kỳ Chưa chốt không có `viewActivity` vì SRS không liệt kê nút này cho kỳ Chưa chốt và D5 chọn "nút theo SRS"; Figma M5 có nút nhưng không có dữ liệu để hiện.
8. "Ngày chốt" trên header là thời điểm thao tác chốt (`closedAt`), khác Ngày kết thúc; sửa chốt giữ nguyên `closedAt` và `closedBy`. "Ngày chốt kỳ trước + 1" hiểu là Ngày kết thúc kỳ trước + 1 (D8).
9. `monthEnd`: "ngày chốt tính công nợ của tháng" hiểu là ngày cuối tháng của Ngày kết thúc. Chưa có hoá đơn nên `invoiceDate` luôn `null` ở demo (D7).
10. Quá hạn khi `today > dueDate`; đúng ngày hạn chưa quá hạn. `settled` có `dueState=normal`.
11. Chốt yêu cầu ít nhất một PO; `close` chỉ có khi kỳ Chưa chốt có PO. Ngày kết thúc sau hôm nay bị chặn bằng `Postpaid.EndDateAfterToday` (D8 có ràng buộc, SRS chưa có message).
12. Chỉnh sửa chốt nhận `documentIds` là danh sách cuối, gỡ file khi lưu; tối đa 20 file mỗi kỳ; file tạm hết hạn sau 24 giờ; nhận cả `.jpeg`. Message vượt dung lượng đổi "250MB" của SC-10 thành "10MB" theo D11.
13. Thanh toán `full` luôn lưu đúng số còn phải trả do BE tính, bỏ qua `amount` client gửi. `paidAt` không được sau `now`. Số tiền luôn > 0 nên trường hợp "Tổng TT = 0 → Chưa thanh toán" của UC12.05.04 không xảy ra; công thức vẫn giữ nhánh `unpaid`. Không có xoá lần thanh toán.
14. Thông báo `updatePayment` dùng mẫu câu tự đặt ("vừa được cập nhật ghi nhận thanh toán kỳ …"); người nhận của thông báo thanh toán là `closedBy` ban đầu của kỳ. Người nhận của chốt là mọi actor demo có `postpaid.pay`. Chưa có endpoint đánh dấu đã đọc.
15. Nội dung lịch sử định dạng số tiền `25,000,000 đ` như Figma và ngày `DD/MM`; `updateClosing` ghi khoảng ngày sau khi sửa.
16. Tìm NCC không phân biệt hoa thường và dấu, tối đa 50 kết quả, không phân trang (Common Rules 2.2 chưa chi tiết cho dropdown này, D17). Năm có trong dropdown là từ năm hiện tại lùi về năm có PO sớm nhất.
17. File xuất có một sheet với cột như mục Xuất báo cáo; SRS 2.19 không định nghĩa cột.
18. Seed dùng ngày tương đối với đồng hồ lúc seed và có `POST P/demo/reset` cho autotest; đồng hồ cố định qua `orca.postpaid.clock.fixed-instant`. Tên NCC, mã PO và số tiền seed là dữ liệu giả.
19. Các message đánh dấu "tự đặt" ở bảng Lỗi chưa có trong SRS.

[c-lifecycle]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/256835699
[c-overview]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/256802920
[c-detail]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/257228832
[c-close]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/257327114
[c-payment]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/257294415
[c-common]: https://deltavn.atlassian.net/wiki/spaces/LG/pages/253067265
