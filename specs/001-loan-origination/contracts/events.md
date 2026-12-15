# Contract: Events (Kafka)

Nguồn: đề mục 6.3, 8.1, 8.2. Đúng **4 topic**, mỗi topic một `.DLT`. Message key = mã hồ sơ (`aggregateId`). Schema JSON chi tiết sẽ nằm ở `contracts/events/` (viết trước code, nguyên tắc VI).

## Envelope chung (`common-lib`)

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `eventId` | uuid | Duy nhất; khoá dedup của Inbox; bản redelivery/replay giữ nguyên |
| `eventType` | string | Xem bảng dưới |
| `version` | int | Bắt đầu `1`; tăng khi đổi hợp đồng payload |
| `occurredAt` | ISO-8601 UTC | |
| `traceId` | string | Không đổi suốt hành trình của hồ sơ qua các hop; consumer luôn đặt MDC từ trường này |
| `correlationId` | string | Không đổi suốt saga của một hồ sơ (= mã hồ sơ nếu chưa có) |
| `aggregateId` | uuid | Mã hồ sơ; **bằng Kafka key** |
| `producer` | string | Tên service phát |
| `payload` | object | Theo loại event |

Consumer bỏ qua `eventType` không thuộc phần mình xử lý (log DEBUG, vẫn commit offset); `version` lạ hoặc thiếu trường bắt buộc → vào `<topic nguồn>.DLT` ngay (không retry). Producer kiểm JSON Schema trong `common-lib` trước khi ghi outbox. Header Kafka bổ sung (không thuộc envelope): `x-consumer-group`, `x-exception` (trên `.DLT`), `x-replay=true` (khi Admin replay).

## Topic, producer, loại event

| Topic | Producer | `eventType` | Consumer phản ứng |
|---|---|---|---|
| `loan-applications` | Loan | `LoanSubmitted` | Credit Scoring (xử lý), Admin (read model) |
| | | `LoanCancelled` | Admin (read model); Credit Scoring bỏ qua |
| | | `LoanFailed` | Notification (`LOAN_FAILED`), Admin (`FAILED`); Credit Scoring bỏ qua. **Ngoại lệ D-2** so với bảng §8.2: Notification nghe thêm `loan-applications` |
| `scoring-results` | Credit Scoring | `ScoringCompleted` | Loan, Approval, Admin |
| | | `ScoringFailed` | Loan (đầu vào để `→FAILED`); Admin (chỉ `failure_claim`) |
| `approval-decisions` | Approval | `ApprovalQueued` | Admin (thông tin); Loan/Notification/Disbursement bỏ qua |
| | | `ApprovalApproved` | Loan (`→APPROVED`), Notification (`APPROVED`), Disbursement (giải ngân), Admin |
| | | `ApprovalRejected` | Loan (`→REJECTED`), Notification (`REJECTED`), Admin; Disbursement bỏ qua |
| | | `ApprovalEnqueueFailed` | Loan (đầu vào để `→FAILED`); Admin (chỉ `failure_claim`) |
| `disbursements` | Disbursement | `DisbursementSucceeded` | Loan (ghi chú timeline), Notification (`DISBURSED`), Admin |
| | | `DisbursementFailed` | Loan (ghi chú), Admin; Notification bỏ qua (chờ bù trừ) |
| | | `DisbursementCompensated` | Loan (ghi chú), Notification (`DISBURSEMENT_COMPENSATED`), Admin |

Bảng khớp đề 8.2 **trừ D-2** (Notification nghe `loan-applications` chỉ để nhận `LoanFailed`). Loan là nguồn duy nhất của `FAILED`: `ScoringFailed` và `ApprovalEnqueueFailed` chỉ là tín hiệu cho Loan, và chỉ khi Loan thắng chuyển trạng thái nó mới phát `LoanFailed` (xem research B3). Có đúng bốn `.DLT`: `loan-applications.DLT`, `scoring-results.DLT`, `approval-decisions.DLT`, `disbursements.DLT`; mỗi `.DLT` ghi message của topic nguồn do recoverer nguyên tử (research B3b); Admin đọc bốn `.DLT` để xem.

## Payload (tối thiểu, đã khoá bởi hợp đồng; trường bổ sung chỉ thêm, không đổi nghĩa)

- `LoanSubmitted`: `loanId`, `customerId`, `amount`, `termMonths`, `purpose`, `declaredMonthlyIncome`, `currency`, `submittedAt`.
- `LoanCancelled`: `loanId`, `customerId`, `cancelledAt`, `previousStatus`.
- `LoanFailed`: `loanId`, `customerId`, `cause` (`SCORING_FAILED|APPROVAL_ENQUEUE_FAILED|LOAN_PROCESSING_FAILED`), `previousStatus`, `failedAt`. Chỉ Loan phát, chỉ khi cập nhật sang `FAILED` thắng.
- `ScoringCompleted`: `loanId`, `customerId`, `score`, `band` (`ELIGIBLE|MANUAL_REVIEW|NOT_ELIGIBLE`), `rulesetVersion`, `assessedAt`, và bản chụp hồ sơ (`amount`, `termMonths`, `purpose`, `declaredMonthlyIncome`) để Approval/Admin không phải gọi Loan để lấy dữ liệu hiển thị.
- `ScoringFailed`: `loanId` (= Kafka key), `reason`, `attempts`, `failedAt` (`customerId` không bắt buộc).
- `ApprovalQueued`: `loanId`, `customerId`, `queuedAt`.
- `ApprovalApproved`: `loanId`, `customerId`, `amount`, `decidedBy`, `decidedAt`.
- `ApprovalRejected`: `loanId`, `customerId`, `decidedBy`, `decidedAt`, `rejectReasonCode` (danh mục cố định, xem data-model; ghi chú tự do không bao giờ nằm trong event, BR-09).
- `ApprovalEnqueueFailed`: `loanId` (= Kafka key), `reason`, `attempts`, `failedAt` (`customerId` không bắt buộc).
- `DisbursementSucceeded`: `loanId`, `customerId`, `amount`, `disbursedAt`, `simulated=true`.
- `DisbursementFailed`: `loanId`, `customerId`, `amount`, `reason`, `failedAt`, `simulated=true`.
- `DisbursementCompensated`: `loanId`, `customerId`, `compensatedAt`, `simulated=true`.

## Quy tắc xử lý (mọi consumer)

1. Giao dịch DB: chèn `inbox_event(eventId, consumer)`; xung đột khoá thì bỏ qua (BR-11), trừ khi dòng cũ có `outcome='DEAD_LETTERED'` và message có header `x-replay=true` (cho phép xử lại) → áp dụng thay đổi nghiệp vụ → ghi `outbox_event` nếu cần → commit.
2. Sau khi commit mới `acknowledge` offset (tắt auto-commit).
3. Lỗi riêng của message: retry mũ 1s→8s, 4 lần thử lại (research A2). Lỗi hạ tầng theo allowlist SQLState/Kafka không tính vào hạn mức: listener tạm dừng, thử lại, tối đa 10 phút. Hết hạn mức hoặc hết 10 phút → recoverer nguyên tử (research B3b), **một giao dịch DB**: chèn inbox `DEAD_LETTERED` (0 dòng thì chỉ ack), hook của service (Credit Scoring: `ScoringFailed`; Approval: `ApprovalEnqueueFailed`; Disbursement: lỗi + bù trừ; Loan: `FAILED` + `LoanFailed` với tín hiệu thất bại), và outbox bản sao sang `<topic nguồn>.DLT`; commit rồi ack. Không gửi DLT trực tiếp.
4. Loan áp dụng chuyển trạng thái bằng cập nhật có điều kiện; chuyển bị từ chối thì ghi `loan_event_rejection` (không nuốt lỗi).
