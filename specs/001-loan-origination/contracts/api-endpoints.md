# Contract: Endpoint theo service

Đầu vào cho 7 file OpenAPI hoàn chỉnh (`contracts/openapi/*.yaml`, viết trước code). Mọi lỗi dùng `ErrorEnvelope` (`code`, `message`, `traceId`, `timestamp`, `fieldErrors[]` khi validate), không có stack trace. Mọi response có header `X-Trace-Id`. `/api/v1/**` cần JWT người dùng đúng role; `/internal/**` cần JWT `SERVICE` với audience đúng service.

## Customer (8081)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| GET | `/api/v1/customers/me` | CUSTOMER | Thông tin cá nhân của mình |
| GET | `/internal/customers/{sub}/eligibility` | SERVICE (chỉ `azp=loan-service`) | `{exists, active, customerId}` (`customerId` = `sub`); tạo hồ sơ khách hàng lúc cần bằng `ON CONFLICT`, đồng bộ `active` với `enabled` |

## Loan (8082)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| POST | `/api/v1/loans` | CUSTOMER | Gửi hồ sơ; header `Idempotency-Key` bắt buộc. Tra khoá trước (cùng khoá + nội dung → `200` hồ sơ cũ, không gọi Customer); `201` mới; `409 ACTIVE_LOAN_EXISTS`, `409 IDEMPOTENCY_KEY_REUSED`; `400` kèm `fieldErrors` (BR-02); `403 CUSTOMER_INACTIVE`; `503` nếu Customer không trả lời |
| GET | `/api/v1/loans` | CUSTOMER | Danh sách hồ sơ của mình, sắp theo `id` giảm dần (thời gian tạo) |
| GET | `/api/v1/loans/{id}` | CUSTOMER | Chi tiết và trạng thái; `404` nếu không phải của mình (BR-08); không trả điểm (BR-09) |
| POST | `/api/v1/loans/{id}/cancel` | CUSTOMER | Huỷ; `409 LOAN_NOT_CANCELLABLE` nếu đã `WAITING_APPROVAL` hoặc trạng thái cuối |
| POST | `/internal/loans/status` | SERVICE (chỉ `azp=approval-service`) | Body `{loanIds[]}` → `[{loanId, status}]`; dùng khi liệt kê hàng chờ và trước khi quyết định (D-1) |

Request gửi hồ sơ: `amount`, `termMonths`, `purpose`, `declaredMonthlyIncome`, `currency="VND"`. Giới hạn theo đề mục 4.

## Credit Scoring (8083)

Không có API công khai. Nội bộ (SERVICE, audience `scoring-service`; `azp` chỉ `e2e-verifier` ở profile kiểm thử, không service nào gọi): `GET /internal/assessments/{loanId}`; `GET /internal/ruleset` (phiên bản và công thức đang dùng).

## Approval (8084)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| GET | `/api/v1/approvals/queue` | OFFICER | Hàng chờ chung (`QUEUED` và Loan báo `WAITING_APPROVAL`) kèm điểm số, khung điểm, bản chụp hồ sơ; cả ba khung; `503` nếu Loan không trả lời |
| POST | `/api/v1/approvals/{loanId}/decision` | OFFICER | Body `{outcome: APPROVED\|REJECTED, reasonCode?, note?}`; `reasonCode` (danh mục cố định) bắt buộc khi từ chối, `note` chỉ lưu nội bộ. Kiểm theo thứ tự: JWT, vai trò hiệu lực ở Keycloak, `jwt.sub ≠ chủ hồ sơ`, trạng thái ở Loan. `403 ROLE_CONFLICT` (BR-07); `403 SELF_DECISION`; `409 ALREADY_DECIDED` (BR-04/BR-05); `409 LOAN_NOT_DECIDABLE` (hồ sơ huỷ/FAILED hoặc chưa `WAITING_APPROVAL`); `503 DEPENDENCY_UNAVAILABLE` |
| GET | `/internal/decisions/{loanId}` | SERVICE (chỉ `azp=e2e-verifier`, profile kiểm thử; không service nào gọi) | Quyết định đã ghi |

## Disbursement (8085)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| GET | `/api/v1/disbursements?loanId=` | CUSTOMER | Kết quả giải ngân hồ sơ của mình (BR-08) |
| GET | `/internal/disbursements/{loanId}` | SERVICE (chỉ `azp=e2e-verifier`, profile kiểm thử; không service nào gọi) | Bản ghi giải ngân |

## Notification (8086)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| GET | `/api/v1/notifications` | CUSTOMER | Thông báo của mình, có `unreadCount` |
| POST | `/api/v1/notifications/{id}/read` | CUSTOMER | Đánh dấu đã đọc (chỉ của mình) |
| GET | `/internal/notifications?loanId=` | SERVICE (chỉ `azp=e2e-verifier`, profile kiểm thử; không service nào gọi) | Danh sách theo hồ sơ (kiểm chứng BR-11) |

## Admin (8087)

| Phương thức | Đường dẫn | Vai | Mô tả |
|---|---|---|---|
| POST | `/api/v1/admin/accounts` | ADMIN | Body `{username, email, fullName, password, temporary=false, role}`; tạo trong Keycloak (hồ sơ khách hàng do Customer tạo lúc cần) |
| POST | `/api/v1/admin/accounts/{subject}/disable` | ADMIN | Vô hiệu hoá trong Keycloak; có hiệu lực ngay ở bước gửi hồ sơ |
| POST | `/api/v1/admin/accounts/{subject}/roles` | ADMIN | Cấp quyền trong khoá tư vấn theo subject, đọc vai trò hiệu lực trước và sau; `409 ROLE_CONFLICT` (BR-07 lớp 1, hoàn tác quyền vừa cấp); thu hồi phiên Keycloak |
| DELETE | `/api/v1/admin/accounts/{subject}/roles/{role}` | ADMIN | Thu hồi quyền |
| GET | `/api/v1/admin/loans` | ADMIN | Read model hồ sơ toàn hệ thống (kèm điểm số và khung điểm, Q2) |
| GET | `/api/v1/admin/failed-events` | ADMIN | Event lỗi vĩnh viễn (từ `.DLT`) |
| POST | `/api/v1/admin/failed-events/{id}/replay` | ADMIN | Replay theo tác động của event (research B5); `409 REPLAY_NOT_ALLOWED` nếu thiếu `loanId`/`eventId`, hồ sơ không có trong read model, hoặc message cần Loan áp dụng mà hồ sơ đã `FAILED`/`CANCELLED` |
| GET | `/api/v1/admin/permission-log`, `/api/v1/admin/replay-log` | ADMIN | Log bất biến |

Admin không có endpoint nào quyết định hồ sơ (BR-06). `ROLE` thuộc `{CUSTOMER, OFFICER, ADMIN}`; không cấp `SERVICE` qua API.

## Mã lỗi chung

`VALIDATION_FAILED`(400), `UNAUTHENTICATED`(401), `FORBIDDEN`(403), `NOT_FOUND`(404), `CONFLICT`/mã cụ thể ở trên (409), `DEPENDENCY_UNAVAILABLE`(503), `INTERNAL_ERROR`(500, thông báo chung, không stack trace).
